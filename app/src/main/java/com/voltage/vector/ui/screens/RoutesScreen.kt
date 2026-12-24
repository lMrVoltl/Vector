package com.voltage.vector.ui.screens

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.voltage.vector.data.AppSettings
import com.voltage.vector.data.DomainRule
import com.voltage.vector.data.DomainRuleAction
import com.voltage.vector.data.SplitAppMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

private data class InstalledAppItem(
    val name: String,
    val packageName: String
)

private data class AutoRulePreset(
    val id: String,
    val title: String,
    val subtitle: String
)

private val AUTO_RULE_PRESETS = listOf(
    AutoRulePreset("ru_direct", "Российские сайты (.ru / .рф)", "Напрямую без прокси для максимальной скорости"),
    AutoRulePreset("banks_direct", "Банки и Госуслуги", "Сбер, Т-Банк, Альфа, Госуслуги — напрямую"),
    AutoRulePreset("youtube_byedpi", "YouTube и Discord → ByeDPI", "Обход DPI напрямую без потери скорости"),
    AutoRulePreset("ads_block", "Блокировка рекламы и трекеров", "Сброс рекламных доменов на уровне маршрута")
)

@Composable
fun RoutesScreen(
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit
) {
    var subTab by remember { mutableIntStateOf(0) } // 0 = Сайты и Авто, 1 = Приложения
    var showAddDomainDialog by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = subTab == 0,
                onClick = { subTab = 0 },
                leadingIcon = { Icon(Icons.Rounded.Language, null, Modifier.size(18.dp)) },
                label = { Text("Сайты и автосписки") },
                modifier = Modifier.weight(1f)
            )
            FilterChip(
                selected = subTab == 1,
                onClick = { subTab = 1 },
                leadingIcon = { Icon(Icons.Rounded.Apps, null, Modifier.size(18.dp)) },
                label = { Text("Приложения (${settings.selectedAppPackages.size})") },
                modifier = Modifier.weight(1f)
            )
        }

        androidx.compose.animation.AnimatedContent(
            targetState = subTab,
            transitionSpec = {
                val dir = if (targetState >= initialState) 1 else -1
                com.voltage.vector.ui.components.hyperOsTabTransition(dir)
            },
            label = "routesSubTab",
            modifier = Modifier.weight(1f)
        ) { currentSubTab ->
            if (currentSubTab == 0) {
                DomainsAndAutoRulesTab(
                    settings = settings,
                    onUpdateSettings = onUpdateSettings,
                    onOpenAddDomain = { showAddDomainDialog = true }
                )
            } else {
                SplitAppsTab(
                    settings = settings,
                    onUpdateSettings = onUpdateSettings
                )
            }
        }
    }

    if (showAddDomainDialog) {
        var domainInput by remember { mutableStateOf("") }
        var action by remember { mutableStateOf(DomainRuleAction.DIRECT) }

        AlertDialog(
            onDismissRequest = { showAddDomainDialog = false },
            title = { Text("Добавить правило сайта") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = domainInput,
                        onValueChange = { domainInput = it },
                        label = { Text("Домен (например: youtube.com)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DomainRuleAction.entries.take(2).forEach { act ->
                            FilterChip(
                                selected = action == act,
                                onClick = { action = act },
                                label = { Text(act.label) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DomainRuleAction.entries.drop(2).forEach { act ->
                            FilterChip(
                                selected = action == act,
                                onClick = { action = act },
                                label = { Text(act.label) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = domainInput.isNotBlank(),
                    onClick = {
                        val clean = domainInput.trim()
                            .removePrefix("https://")
                            .removePrefix("http://")
                            .substringBefore("/")
                        val newRule = DomainRule(UUID.randomUUID().toString(), clean, action)
                        onUpdateSettings(settings.copy(domainRules = settings.domainRules + newRule))
                        showAddDomainDialog = false
                    }
                ) { Text("Добавить") }
            },
            dismissButton = {
                TextButton(onClick = { showAddDomainDialog = false }) { Text("Отмена") }
            }
        )
    }
}

@Composable
private fun DomainsAndAutoRulesTab(
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit,
    onOpenAddDomain: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                text = "Автоматические списки маршрутов",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp)
            )
        }

        items(AUTO_RULE_PRESETS, key = { it.id }) { preset ->
            val enabled = preset.id in settings.autoRuleSets
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            val next = if (enabled) settings.autoRuleSets - preset.id else settings.autoRuleSets + preset.id
                            onUpdateSettings(settings.copy(autoRuleSets = next))
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(preset.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Text(
                            preset.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = enabled,
                        onCheckedChange = {
                            val next = if (it) settings.autoRuleSets + preset.id else settings.autoRuleSets - preset.id
                            onUpdateSettings(settings.copy(autoRuleSets = next))
                        }
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Мои сайты (${settings.domainRules.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 4.dp)
                )
                TextButton(onClick = onOpenAddDomain) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Добавить сайт")
                }
            }
        }

        if (settings.domainRules.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    )
                ) {
                    Text(
                        text = "Здесь можно добавить конкретные домены и выбрать для каждого: пускать в прокси, напрямую, через ByeDPI или блокировать.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(settings.domainRules, key = { it.id }) { rule ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateItem(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(rule.domain, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text(
                                text = "Маршрут: ${rule.action.label}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = {
                            onUpdateSettings(settings.copy(domainRules = settings.domainRules.filterNot { it.id == rule.id }))
                        }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Удалить", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SplitAppsTab(
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit
) {
    val context = LocalContext.current
    var apps by remember { mutableStateOf<List<InstalledAppItem>>(emptyList()) }
    var search by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            pm.getInstalledApplications(PackageManager.GET_META_DATA)
                .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 && it.packageName != context.packageName }
                .map {
                    InstalledAppItem(
                        name = pm.getApplicationLabel(it).toString(),
                        packageName = it.packageName
                    )
                }
                .sortedBy { it.name.lowercase() }
        }
    }

    val filtered = remember(apps, search) {
        if (search.isBlank()) apps
        else apps.filter {
            it.name.contains(search, ignoreCase = true) || it.packageName.contains(search, ignoreCase = true)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SplitAppMode.entries.forEach { mode ->
                FilterChip(
                    selected = settings.splitAppMode == mode,
                    onClick = { onUpdateSettings(settings.copy(splitAppMode = mode)) },
                    label = { Text(mode.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            placeholder = { Text("Поиск приложения...") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(8.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(filtered, key = { it.packageName }) { app ->
                val checked = app.packageName in settings.selectedAppPackages
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val next = if (checked) {
                                    settings.selectedAppPackages - app.packageName
                                } else {
                                    settings.selectedAppPackages + app.packageName
                                }
                                onUpdateSettings(settings.copy(selectedAppPackages = next))
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(app.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                app.packageName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Checkbox(
                            checked = checked,
                            onCheckedChange = {
                                val next = if (it) {
                                    settings.selectedAppPackages + app.packageName
                                } else {
                                    settings.selectedAppPackages - app.packageName
                                }
                                onUpdateSettings(settings.copy(selectedAppPackages = next))
                            }
                        )
                    }
                }
            }
        }
    }
}
