package com.voltage.vector.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.voltage.vector.data.ServerNode
import com.voltage.vector.data.SubscriptionItem
import com.voltage.vector.ui.components.vectorSpring
import java.util.Locale

@Composable
fun SubscriptionsScreen(
    subscriptions: List<SubscriptionItem>,
    nodes: List<ServerNode>,
    isLoading: Boolean,
    isPinging: Boolean,
    statusMessage: String?,
    onAddSubscriptionUrl: (url: String, name: String) -> Unit,
    onAddRawLinks: (raw: String, name: String) -> Unit,
    onRefreshSubscription: (SubscriptionItem) -> Unit,
    onRefreshAll: () -> Unit,
    onToggleSubscription: (SubscriptionItem, Boolean) -> Unit,
    onDeleteSubscription: (SubscriptionItem) -> Unit,
    onPingAll: () -> Unit,
    showAddDialog: Boolean,
    onDismissAddDialog: () -> Unit,
    onOpenAddDialog: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val enabledSubIds = subscriptions.filter { it.enabledInPool }.map { it.id }.toSet()
    val poolNodes = nodes.filter { it.subscriptionId in enabledSubIds }
    val aliveCount = poolNodes.count { it.pingMs > 0 }
    val bestPing = poolNodes.mapNotNull { it.pingMs.takeIf { p -> p > 0 } }.minOrNull()
    val hasHttpSubs = subscriptions.any { it.url.startsWith("http") }

    Column(modifier = Modifier.fillMaxSize()) {
        // Сводная Bento-карточка пула
        AnimatedVisibility(
            visible = subscriptions.isNotEmpty(),
            enter = expandVertically(vectorSpring()) + fadeIn(tween(200)),
            exit = shrinkVertically(vectorSpring()) + fadeOut(tween(150))
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 6.dp),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.18f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PoolStatCell("Подписки", "${enabledSubIds.size}/${subscriptions.size}")
                    PoolStatCell("Узлы в пуле", "${poolNodes.size}")
                    PoolStatCell("Живых", "$aliveCount")
                    PoolStatCell("Лучший", bestPing?.let { "$it мс" } ?: "--")
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilledTonalButton(
                onClick = onOpenAddDialog,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(18.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Добавить", maxLines = 1)
            }

            if (hasHttpSubs) {
                OutlinedButton(
                    onClick = onRefreshAll,
                    enabled = !isLoading,
                    shape = RoundedCornerShape(18.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Rounded.Sync, contentDescription = "Обновить все", modifier = Modifier.size(18.dp))
                }
            }

            OutlinedButton(
                onClick = onPingAll,
                enabled = nodes.isNotEmpty() && !isPinging,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(18.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
            ) {
                if (isPinging) {
                    CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(if (isPinging) "Пинг..." else "Пинг всех", maxLines = 1)
            }
        }

        AnimatedVisibility(
            visible = isLoading,
            enter = expandVertically(vectorSpring()) + fadeIn(tween(180)),
            exit = shrinkVertically(vectorSpring()) + fadeOut(tween(160))
        ) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(8.dp))
            )
        }

        AnimatedVisibility(
            visible = !statusMessage.isNullOrBlank(),
            enter = expandVertically(vectorSpring()) + fadeIn(tween(200)),
            exit = shrinkVertically(vectorSpring()) + fadeOut(tween(160))
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer
                )
            ) {
                Text(
                    text = statusMessage.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        if (subscriptions.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Dns,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(36.dp)
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "Подписок пока нет",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Добавь ссылки подписок (как в Happ) или ключи vless://, vmess://, trojan://, ss://, hy2://, tuic:// — Volt Vector объединит их в один общий пул.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(18.dp))
                Button(
                    onClick = onOpenAddDialog,
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Icon(Icons.Rounded.Link, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Добавить подписку")
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 6.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(subscriptions, key = { it.id }) { sub ->
                    val subNodes = nodes.filter { it.subscriptionId == sub.id }
                    val subBestPing = subNodes.mapNotNull { it.pingMs.takeIf { p -> p > 0 } }.minOrNull()
                    val protocolCounts = remember(subNodes) {
                        subNodes.groupingBy { it.protocol.uppercase() }.eachCount()
                    }

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateItem()
                            .animateContentSize(animationSpec = vectorSpring()),
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                        border = BorderStroke(
                            1.dp,
                            if (sub.enabledInPool) MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                        )
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = sub.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = buildString {
                                            append("${subNodes.size} узлов")
                                            if (subBestPing != null) append(" • лучший $subBestPing мс")
                                            append(" • ${formatRelativeTime(sub.updatedAt)}")
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Switch(
                                    checked = sub.enabledInPool,
                                    onCheckedChange = { onToggleSubscription(sub, it) }
                                )
                            }

                            if (protocolCounts.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    protocolCounts.entries.sortedByDescending { it.value }.forEach { (proto, count) ->
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                                        ) {
                                            Text(
                                                text = "$proto: $count",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontWeight = FontWeight.Medium,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            if (sub.totalBytes > 0 && sub.usedBytes >= 0) {
                                Spacer(modifier = Modifier.height(10.dp))
                                val targetRatio = (sub.usedBytes.toFloat() / sub.totalBytes.toFloat()).coerceIn(0f, 1f)
                                val animatedRatio by animateFloatAsState(
                                    targetValue = targetRatio,
                                    animationSpec = vectorSpring(),
                                    label = "subTrafficRatio"
                                )
                                LinearProgressIndicator(
                                    progress = { animatedRatio },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Трафик: ${formatBytes(sub.usedBytes)} / ${formatBytes(sub.totalBytes)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                if (sub.url.startsWith("http")) {
                                    IconButton(onClick = { onRefreshSubscription(sub) }) {
                                        Icon(Icons.Rounded.Refresh, contentDescription = "Обновить")
                                    }
                                }
                                IconButton(onClick = { onDeleteSubscription(sub) }) {
                                    Icon(
                                        Icons.Rounded.Delete,
                                        contentDescription = "Удалить",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var inputText by remember { mutableStateOf("") }
        var customName by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = onDismissAddDialog,
            title = { Text("Добавить подписку или ключи") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = customName,
                        onValueChange = { customName = it },
                        label = { Text("Название (необязательно)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        label = { Text("https://... или vless:// / trojan:// / ss:// / tuic://") },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(
                        onClick = {
                            val clip = clipboard.getText()?.text.orEmpty()
                            if (clip.isNotBlank()) inputText = clip
                        }
                    ) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Вставить из буфера обмена")
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = inputText.isNotBlank(),
                    onClick = {
                        val trimmed = inputText.trim()
                        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                            onAddSubscriptionUrl(trimmed, customName.trim())
                        } else {
                            onAddRawLinks(trimmed, customName.trim().ifBlank { "Мои ключи" })
                        }
                        onDismissAddDialog()
                    }
                ) {
                    Text("Импорт")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissAddDialog) {
                    Text("Отмена")
                }
            }
        )
    }
}

@Composable
private fun PoolStatCell(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
        )
    }
}

private fun formatRelativeTime(timestampMs: Long): String {
    val diffSec = ((System.currentTimeMillis() - timestampMs) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60 -> "только что"
        diffSec < 3600 -> "${diffSec / 60} мин назад"
        diffSec < 86400 -> "${diffSec / 3600} ч назад"
        else -> "${diffSec / 86400} д назад"
    }
}

private fun formatBytes(bytes: Long): String {
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    return if (gb >= 1.0) {
        String.format(Locale.US, "%.1f ГБ", gb)
    } else {
        val mb = bytes / (1024.0 * 1024.0)
        String.format(Locale.US, "%.0f МБ", mb)
    }
}
