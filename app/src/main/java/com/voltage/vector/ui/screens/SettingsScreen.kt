package com.voltage.vector.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.voltage.vector.BuildConfig
import com.voltage.vector.data.AppSettings
import com.voltage.vector.data.ThemeMode
import com.voltage.vector.data.VectorLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

private data class ReleaseInfo(
    val tagName: String,
    val notes: String,
    val apkUrl: String?
)

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var showByeDpiDialog by remember { mutableStateOf(false) }
    var showDnsDialog by remember { mutableStateOf(false) }
    var updateStatus by remember { mutableStateOf("Текущая версия: v${BuildConfig.VERSION_NAME}") }
    var availableRelease by remember { mutableStateOf<ReleaseInfo?>(null) }
    var isDownloadingUpdate by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }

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
                    subtitle = "Идентификатор устройства • ${settings.hwid.take(12)}...",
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
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp)
                SettingsClickRow(
                    icon = Icons.Rounded.NetworkCheck,
                    iconTint = Color(0xFF0077B6),
                    iconBg = Color(0x220077B6),
                    title = "URL проверки доступности",
                    subtitle = when {
                        settings.testUrl.contains("cloudflare") -> "Cloudflare (cp.cloudflare.com)"
                        settings.testUrl.contains("apple") -> "Apple (captive.apple.com)"
                        else -> "Google (gstatic.com/generate_204)"
                    },
                    onClick = {
                        val urls = listOf(
                            "https://www.gstatic.com/generate_204",
                            "https://cp.cloudflare.com/generate_204",
                            "http://captive.apple.com/hotspot-detect.html"
                        )
                        val idx = urls.indexOf(settings.testUrl).takeIf { it >= 0 } ?: 0
                        onUpdateSettings(settings.copy(testUrl = urls[(idx + 1) % urls.size]))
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
                    title = "MTU интерфейса TUN",
                    subtitle = "${settings.mtu} байт (нажми для смены)",
                    onClick = {
                        val options = listOf(1280, 1400, 1420, 1450, 1500)
                        val idx = options.indexOf(settings.mtu).takeIf { it >= 0 } ?: options.lastIndex
                        onUpdateSettings(settings.copy(mtu = options[(idx + 1) % options.size]))
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp)
                SettingsClickRow(
                    icon = Icons.Rounded.Bolt,
                    iconTint = Color(0xFF00B4D8),
                    iconBg = Color(0x2200B4D8),
                    title = "DNS-сервер (DoH по :443)",
                    subtitle = settings.dnsServer,
                    onClick = { showDnsDialog = true }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp)
                SettingsSwitchRow(
                    icon = Icons.Rounded.Tune,
                    iconTint = Color(0xFF0096C7),
                    iconBg = Color(0x220096C7),
                    title = "Маршрутизация IPv6",
                    subtitle = "Включать IPv6 на TUN (выкл. рекомендуется для РФ-сетей)",
                    checked = settings.enableIpv6,
                    onCheckedChange = { onUpdateSettings(settings.copy(enableIpv6 = it)) }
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
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp)
                SettingsClickRow(
                    icon = Icons.Rounded.Security,
                    iconTint = Color(0xFF2A9D8F),
                    iconBg = Color(0x222A9D8F),
                    title = "Обновить кеш сертификатов TLS",
                    subtitle = "Пересоздать android_ca_bundle.pem из системы",
                    onClick = {
                        val f = File(context.filesDir, "android_ca_bundle.pem")
                        val deleted = runCatching { if (f.exists()) f.delete() else false }.getOrDefault(false)
                        VectorLogger.info(
                            "Settings",
                            if (deleted) "Кеш CA сброшен — пересоздастся при следующем подключении"
                            else "Кеш CA будет создан при подключении"
                        )
                    }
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
                            val result = fetchLatestGithubRelease()
                            result.onSuccess { rel ->
                                val latestClean = rel.tagName.removePrefix("v")
                                if (latestClean == BuildConfig.VERSION_NAME) {
                                    updateStatus = "Установлена последняя версия (${rel.tagName})"
                                } else {
                                    updateStatus = "Доступна версия ${rel.tagName} (нажмите для установки)"
                                    availableRelease = rel
                                }
                            }.onFailure { err ->
                                updateStatus = err.localizedMessage ?: "Ошибка проверки обновлений"
                            }
                        }
                    }
                )
            }
        }
    }

    if (availableRelease != null) {
        val rel = availableRelease!!
        AlertDialog(
            onDismissRequest = { if (!isDownloadingUpdate) availableRelease = null },
            title = { Text("Доступно обновление ${rel.tagName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Установлена: v${BuildConfig.VERSION_NAME}\nНовая: ${rel.tagName}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (rel.notes.isNotBlank()) {
                        Text(
                            text = rel.notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isDownloadingUpdate) {
                        LinearProgressIndicator(
                            progress = { downloadProgress },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "Скачивание: ${(downloadProgress * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isDownloadingUpdate && !rel.apkUrl.isNullOrBlank(),
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                            !context.packageManager.canRequestPackageInstalls()
                        ) {
                            updateStatus = "Разрешите установку из этого источника и нажмите снова"
                            val intent = Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:${context.packageName}")
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(intent)
                            return@Button
                        }

                        scope.launch {
                            isDownloadingUpdate = true
                            downloadProgress = 0f
                            val dl = downloadAndInstallApk(context, rel.apkUrl!!) { progress ->
                                downloadProgress = progress
                            }
                            isDownloadingUpdate = false
                            dl.onSuccess {
                                availableRelease = null
                                updateStatus = "Установщик запущен (${rel.tagName})"
                            }.onFailure { err ->
                                updateStatus = "Ошибка скачивания: ${err.localizedMessage}"
                                VectorLogger.error("Updater", "Сбой обновления: ${err.localizedMessage}")
                            }
                        }
                    }
                ) {
                    Text(if (isDownloadingUpdate) "Загрузка..." else "Скачать и установить")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isDownloadingUpdate,
                    onClick = { availableRelease = null }
                ) { Text("Позже") }
            }
        )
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
                    Text(
                        text = "QUIC (UDP:443) блокируется автоматически в режимах ByeDPI и Гибрид, чтобы YouTube шёл по TCP.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { args = "--disorder 1 --split 1+s --tlsrec 1+s" }) { Text("Базовый") }
                        TextButton(onClick = { args = "--split 1 --disorder 1 --tlsrec 1+s --drop-sack" }) { Text("Агрессивный") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { args = "-d1 -s1+s -r1+s -At,r,s -s1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s" }) { Text("Авто-перебор") }
                        TextButton(onClick = { args = "-s1 -r1+s -Mh,d" }) { Text("HTTP+TLS") }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val trimmed = args.trim().ifBlank { "--disorder 1 --split 1+s --tlsrec 1+s" }
                    onUpdateSettings(settings.copy(byeDpiArgs = trimmed))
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
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ),
            border = BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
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

private suspend fun fetchLatestGithubRelease(): Result<ReleaseInfo> = withContext(Dispatchers.IO) {
    runCatching {
        val conn = (URL("https://api.github.com/repos/lMrVoltl/Vector/releases/latest")
            .openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 10000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "VoltVector")
        }
        if (conn.responseCode == 404) {
            throw IllegalStateException("Релизов на GitHub пока нет (текущая v${BuildConfig.VERSION_NAME})")
        }
        if (conn.responseCode !in 200..299) {
            throw IllegalStateException("GitHub API вернул HTTP ${conn.responseCode}")
        }
        val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        val tag = json.optString("tag_name", "unknown")
        val notes = json.optString("body", "")
        val assets = json.optJSONArray("assets")
        var apkUrl: String? = null
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                val name = asset.optString("name", "")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    apkUrl = asset.optString("browser_download_url")
                    break
                }
            }
        }
        ReleaseInfo(tagName = tag, notes = notes, apkUrl = apkUrl)
    }
}

private suspend fun downloadAndInstallApk(
    context: Context,
    apkUrl: String,
    onProgress: (Float) -> Unit
): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val apkFile = File(updatesDir, "VoltVector.apk")
        if (apkFile.exists()) apkFile.delete()

        val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 30000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "VoltVector")
        }
        val total = conn.contentLengthLong.coerceAtLeast(1L)
        var downloaded = 0L

        conn.inputStream.use { input ->
            FileOutputStream(apkFile).use { output ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                    downloaded += read
                    val p = (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    withContext(Dispatchers.Main) { onProgress(p) }
                }
            }
        }

        withContext(Dispatchers.Main) {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
        }
    }
}
