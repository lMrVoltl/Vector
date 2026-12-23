package com.voltage.vector.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.voltage.vector.BuildConfig
import com.voltage.vector.data.AppSettings
import com.voltage.vector.data.ThemeMode
import com.voltage.vector.data.VectorLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit
) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var showByeDpiDialog by remember { mutableStateOf(false) }
    var showDnsDialog by remember { mutableStateOf(false) }
    var updateStatus by remember { mutableStateOf("Текущая версия: ${BuildConfig.VERSION_NAME}") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 6.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SettingsGroupCard(title = "Оформление и отклик") {
                SettingsSwitchRow(
                    icon = Icons.Rounded.Palette,
                    iconTint = Color(0xFF0077B6),
                    iconBg = Color(0x220077B6),
                    title = "Material You (Dynamic Color)",
                    subtitle = "Цвета интерфейса подстраиваются под обои",
                    checked = settings.dynamicColor,
                    onCheckedChange = { onUpdateSettings(settings.copy(dynamicColor = it)) }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp)
                SettingsClickRow(
                    icon = Icons.Rounded.DarkMode,
                    iconTint = Color(0xFF0096C7),
                    iconBg = Color(0x220096C7),
                    title = "Тема оформления",
                    subtitle = settings.themeMode.label,
                    onClick = {
                        val all = ThemeMode.entries
                        val next = all[(all.indexOf(settings.themeMode) + 1) % all.size]
                        onUpdateSettings(settings.copy(themeMode = next))
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp)
                SettingsSwitchRow(
                    icon = Icons.Rounded.Vibration,
                    iconTint = Color(0xFF2A9D8F),
                    iconBg = Color(0x222A9D8F),
                    title = "Тактильный отклик",
                    subtitle = "Мягкая вибрация дуги серверов и кнопок",
                    checked = settings.hapticsEnabled,
                    onCheckedChange = { onUpdateSettings(settings.copy(hapticsEnabled = it)) }
                )
            }
        }

        item {
            SettingsGroupCard(title = "Подписки и автовыбор пула") {
                SettingsSwitchRow(
                    icon = Icons.Rounded.Fingerprint,
                    iconTint = Color(0xFF00B4D8),
                    iconBg = Color(0x2200B4D8),
                    title = "Передавать HWID (как в Happ)",
                    subtitle = "Нажми на HWID ниже, чтобы скопировать • ${settings.hwid.take(12)}...",
                    checked = settings.sendHwid,
                    onCheckedChange = {
                        onUpdateSettings(settings.copy(sendHwid = it))
                        VectorLogger.info("Settings", "Передача HWID: ${if (it) "включена" else "выключена"}")
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp)
                SettingsClickRow(
                    icon = Icons.Rounded.Fingerprint,
                    iconTint = Color(0xFF48CAE4),
                    iconBg = Color(0x2248CAE4),
                    title = "Скопировать HWID устройства",
                    subtitle = settings.hwid,
                    onClick = {
                        clipboard.setText(AnnotatedString(settings.hwid))
                        VectorLogger.info("Settings", "HWID скопирован в буфер обмена")
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp)
                SettingsClickRow(
                    icon = Icons.Rounded.Speed,
                    iconTint = Color(0xFFE76F51),
                    iconBg = Color(0x22E76F51),
                    title = "Допуск переключения (Tolerance)",
                    subtitle = "${settings.pingToleranceMs} мс — защита от частых прыжков",
                    onClick = {
                        val options = listOf(40, 80, 120, 200)
                        val next = options[(options.indexOf(settings.pingToleranceMs) + 1) % options.size]
                        onUpdateSettings(settings.copy(pingToleranceMs = next))
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp)
                SettingsClickRow(
                    icon = Icons.Rounded.NetworkCheck,
                    iconTint = Color(0xFFF4A261),
                    iconBg = Color(0x22F4A261),
                    title = "Интервал проверки узлов",
                    subtitle = "Каждые ${settings.pingIntervalSec} сек",
                    onClick = {
                        val options = listOf(60, 180, 300, 600)
                        val next = options[(options.indexOf(settings.pingIntervalSec) + 1) % options.size]
                        onUpdateSettings(settings.copy(pingIntervalSec = next))
                    }
                )
            }
        }

        item {
            SettingsGroupCard(title = "Сеть, TUN и ByeDPI") {
                SettingsClickRow(
                    icon = Icons.Rounded.Security,
                    iconTint = Color(0xFF2B9348),
                    iconBg = Color(0x222B9348),
                    title = "Стратегия ByeDPI (ciadpi)",
                    subtitle = settings.byeDpiArgs,
                    onClick = { showByeDpiDialog = true }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp)
                SettingsClickRow(
                    icon = Icons.Rounded.Tune,
                    iconTint = Color(0xFF457B9D),
                    iconBg = Color(0x22457B9D),
                    title = "Стек TUN и MTU",
                    subtitle = "Стек: ${settings.tunStack} • MTU: ${settings.mtu}",
                    onClick = {
                        val stacks = listOf("mixed", "system", "gvisor")
                        val nextStack = stacks[(stacks.indexOf(settings.tunStack) + 1) % stacks.size]
                        onUpdateSettings(settings.copy(tunStack = nextStack))
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp)
                SettingsClickRow(
                    icon = Icons.Rounded.Bolt,
                    iconTint = Color(0xFF00B4D8),
                    iconBg = Color(0x2200B4D8),
                    title = "DNS-сервер",
                    subtitle = settings.dnsServer,
                    onClick = { showDnsDialog = true }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp)
                SettingsSwitchRow(
                    icon = Icons.Rounded.Tune,
                    iconTint = Color(0xFF52B788),
                    iconBg = Color(0x2252B788),
                    title = "Обход локальной сети (LAN)",
                    subtitle = "Не направлять роутер и локальные IP в туннель",
                    checked = settings.bypassLan,
                    onCheckedChange = { onUpdateSettings(settings.copy(bypassLan = it)) }
                )
            }
        }

        item {
            SettingsGroupCard(title = "Обновления и бренд VOLTAGE") {
                SettingsClickRow(
                    icon = Icons.Rounded.SystemUpdate,
                    iconTint = Color(0xFF0077B6),
                    iconBg = Color(0x220077B6),
                    title = "Проверить обновления на GitHub",
                    subtitle = updateStatus,
                    onClick = {
                        updateStatus = "Проверяем lMrVoltl/Vector..."
                        scope.launch {
                            updateStatus = checkGithubRelease()
                        }
                    }
                )
            }
        }
    }

    if (showByeDpiDialog) {
        var args by remember { mutableStateOf(settings.byeDpiArgs) }
        AlertDialog(
            onDismissRequest = { showByeDpiDialog = false },
            title = { Text("Аргументы ByeDPI") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = args,
                        onValueChange = { args = it },
                        label = { Text("Параметры запуска ciadpi") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick = { args = "--split 1 --disorder 1 --auto=torst" }) { Text("Базовый") }
                        TextButton(onClick = { args = "--oob 1 --tlsrec 1+s --auto=torst" }) { Text("TLS-OOB") }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateSettings(settings.copy(byeDpiArgs = args.trim()))
                    showByeDpiDialog = false
                }) { Text("Сохранить") }
            },
            dismissButton = {
                TextButton(onClick = { showByeDpiDialog = false }) { Text("Отмена") }
            }
        )
    }

    if (showDnsDialog) {
        var dns by remember { mutableStateOf(settings.dnsServer) }
        AlertDialog(
            onDismissRequest = { showDnsDialog = false },
            title = { Text("DNS-сервер") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = dns,
                        onValueChange = { dns = it },
                        label = { Text("IP DNS-сервера") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick = { dns = "1.1.1.1" }) { Text("Cloudflare") }
                        TextButton(onClick = { dns = "8.8.8.8" }) { Text("Google") }
                        TextButton(onClick = { dns = "94.140.14.14" }) { Text("AdGuard") }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateSettings(settings.copy(dnsServer = dns.trim().ifBlank { "1.1.1.1" }))
                    showDnsDialog = false
                }) { Text("Сохранить") }
            },
            dismissButton = {
                TextButton(onClick = { showDnsDialog = false }) { Text("Отмена") }
            }
        )
    }
}

@Composable
private fun SettingsGroupCard(
    title: String,
    content: @Composable () -> Unit
) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 8.dp, bottom = 6.dp)
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
            )
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SettingsClickRow(
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private suspend fun checkGithubRelease(): String = withContext(Dispatchers.IO) {
    try {
        val conn = (URL("https://api.github.com/repos/lMrVoltl/Vector/releases/latest")
            .openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "VoltVector")
        }
        if (conn.responseCode == 404) {
            return@withContext "Релизов на GitHub пока нет (версия ${BuildConfig.VERSION_NAME})"
        }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val tag = JSONObject(body).optString("tag_name", "unknown")
        "Последний релиз: $tag (установлена ${BuildConfig.VERSION_NAME})"
    } catch (e: Exception) {
        "Ошибка проверки: ${e.localizedMessage ?: "нет сети"}"
    }
}
