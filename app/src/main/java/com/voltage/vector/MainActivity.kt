package com.voltage.vector

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AltRoute
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TrackChanges
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.voltage.vector.data.AppSettings
import com.voltage.vector.data.RoutingMode
import com.voltage.vector.data.ServerNode
import com.voltage.vector.data.ServerViewMode
import com.voltage.vector.data.SingBoxConfigBuilder
import com.voltage.vector.data.SubscriptionItem
import com.voltage.vector.data.SubscriptionParser
import com.voltage.vector.data.ThemeMode
import com.voltage.vector.data.VectorLogger
import com.voltage.vector.data.VectorRepository
import com.voltage.vector.service.VectorVpnService
import com.voltage.vector.ui.components.AnimatedStatusDot
import com.voltage.vector.ui.components.ArcServerItem
import com.voltage.vector.ui.components.PulsingHaloRing
import com.voltage.vector.ui.components.ServerArcCarousel
import com.voltage.vector.ui.components.ServerListCard
import com.voltage.vector.ui.components.bounceClick
import com.voltage.vector.ui.components.hyperOsTabTransition
import com.voltage.vector.ui.components.vectorSnappySpring
import com.voltage.vector.ui.components.vectorSpring
import com.voltage.vector.ui.screens.AnalysisScreen
import com.voltage.vector.ui.screens.RoutesScreen
import com.voltage.vector.ui.screens.SettingsScreen
import com.voltage.vector.ui.screens.SubscriptionsScreen
import com.voltage.vector.ui.theme.VoltVectorTheme
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

private data class NavTab(val label: String, val icon: ImageVector)

class MainActivity : ComponentActivity() {

    private lateinit var repo: VectorRepository

    private var isConnected by mutableStateOf(false)
    private var isConnecting by mutableStateOf(false)
    private var settings by mutableStateOf(AppSettings())
    private var subscriptions by mutableStateOf<List<SubscriptionItem>>(emptyList())
    private var nodes by mutableStateOf<List<ServerNode>>(emptyList())

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            startVpnService()
        } else {
            isConnecting = false
            VectorLogger.warn("VPN", "Пользователь отклонил системное разрешение VPN")
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    private val serviceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                VectorVpnService.ACTION_STATE_CHANGED -> {
                    isConnected = intent.getBooleanExtra(VectorVpnService.EXTRA_IS_RUNNING, false)
                    isConnecting = false
                    VectorLogger.info("VPN", if (isConnected) "Туннель запущен" else "Туннель остановлен")
                }
                VectorVpnService.ACTION_LOG -> {
                    val level = intent.getStringExtra(VectorVpnService.EXTRA_LOG_LEVEL) ?: "INFO"
                    val tag = intent.getStringExtra(VectorVpnService.EXTRA_LOG_TAG) ?: "Core"
                    val msg = intent.getStringExtra(VectorVpnService.EXTRA_LOG_MSG) ?: return
                    when (level) {
                        "ERROR" -> {
                            VectorLogger.error(tag, msg)
                            if (tag in setOf("sing-box", "ByeDPI", "TUN", "TProxy", "Config")) {
                                isConnecting = false
                            }
                        }
                        "WARN" -> VectorLogger.warn(tag, msg)
                        else -> VectorLogger.info(tag, msg)
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()

        repo = VectorRepository(this)
        settings = repo.loadSettings()
        val (loadedSubs, loadedNodes) = repo.loadSubscriptionsAndNodes()
        subscriptions = loadedSubs
        nodes = loadedNodes
        VectorLogger.info("App", "Volt Vector запущен • подписок: ${loadedSubs.size}, узлов: ${loadedNodes.size}")

        isConnected = getSharedPreferences("vector_state", MODE_MULTI_PROCESS)
            .getBoolean(VectorVpnService.EXTRA_IS_RUNNING, false)

        val filter = IntentFilter().apply {
            addAction(VectorVpnService.ACTION_STATE_CHANGED)
            addAction(VectorVpnService.ACTION_LOG)
        }
        ContextCompat.registerReceiver(
            this,
            serviceReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        setContent {
            val darkTheme = when (settings.themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }

            VoltVectorTheme(
                darkTheme = darkTheme,
                dynamicColor = settings.dynamicColor
            ) {
                VoltVectorApp(
                    isConnected = isConnected,
                    isConnecting = isConnecting,
                    settings = settings,
                    subscriptions = subscriptions,
                    nodes = nodes,
                    onUpdateSettings = { updated ->
                        settings = updated
                        repo.saveSettings(updated)
                    },
                    onUpdateData = { newSubs, newNodes ->
                        subscriptions = newSubs
                        nodes = newNodes
                        repo.saveSubscriptionsAndNodes(newSubs, newNodes)
                    },
                    onToggleConnection = { toggleConnection() }
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun onResume() {
        super.onResume()
        val running = getSharedPreferences("vector_state", MODE_MULTI_PROCESS)
            .getBoolean(VectorVpnService.EXTRA_IS_RUNNING, false)
        isConnected = running
        if (running) isConnecting = false
    }

    override fun onDestroy() {
        unregisterReceiver(serviceReceiver)
        super.onDestroy()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun toggleConnection() {
        if (isConnected || isConnecting) {
            isConnecting = false
            startService(Intent(this, VectorVpnService::class.java).apply {
                action = VectorVpnService.ACTION_STOP
            })
        } else {
            val prepareIntent = VpnService.prepare(this)
            if (prepareIntent != null) {
                vpnPermissionLauncher.launch(prepareIntent)
            } else {
                startVpnService()
            }
        }
    }

    private fun startVpnService() {
        isConnecting = true
        val enabledSubIds = subscriptions.filter { it.enabledInPool }.map { it.id }.toSet()
        val activePoolNodes = nodes.filter { it.subscriptionId in enabledSubIds && it.enabledInPool }

        val activeNodeName = if (settings.selectedNodeId == "AUTO_BEST") {
            "Авто-выбор (${activePoolNodes.size})"
        } else {
            activePoolNodes.firstOrNull { it.id == settings.selectedNodeId }?.name ?: "Авто-выбор"
        }

        val buildResult = SingBoxConfigBuilder.buildConfig(settings, activePoolNodes)
        val profileLine = buildResult.warnings.firstOrNull { it.startsWith("Профиль:") }
        if (profileLine != null) {
            VectorLogger.info("Config", profileLine)
        }
        val realWarnings = buildResult.warnings.filterNot { it.startsWith("Профиль:") }
        if (buildResult.skippedNodeCount > 0) {
            VectorLogger.warn(
                "Config",
                "Пропущено некорректных/неподдерживаемых узлов: ${buildResult.skippedNodeCount} из ${activePoolNodes.size}"
            )
            realWarnings.take(3).forEach { w ->
                VectorLogger.warn("Config", w)
            }
        }
        if (settings.routingMode != RoutingMode.BYEDPI && buildResult.validNodeCount == 0) {
            VectorLogger.warn(
                "Config",
                "Нет рабочих прокси-узлов — трафик пойдёт напрямую (проверьте подписки)"
            )
        }

        val configFile = File(filesDir, "singbox_config.json")
        runCatching {
            configFile.writeText(buildResult.json)
        }.onFailure { err ->
            isConnecting = false
            VectorLogger.error("Config", "Не удалось записать singbox_config.json: ${err.message}")
            return
        }

        VectorLogger.info(
            "VPN",
            "Запуск: режим=${settings.routingMode.label}, узел=$activeNodeName, валидных узлов=${buildResult.validNodeCount}/${activePoolNodes.size}"
        )

        val intent = Intent(this, VectorVpnService::class.java).apply {
            action = VectorVpnService.ACTION_START
            putExtra(VectorVpnService.EXTRA_MODE, settings.routingMode.key)
            putExtra(VectorVpnService.EXTRA_NODE_NAME, activeNodeName)
            putExtra(VectorVpnService.EXTRA_BYEDPI_ARGS, settings.byeDpiArgs)
            putExtra(VectorVpnService.EXTRA_DNS, settings.dnsServer)
            putExtra(VectorVpnService.EXTRA_MTU, settings.mtu)
            putExtra(VectorVpnService.EXTRA_ENABLE_IPV6, settings.enableIpv6)
            putExtra(VectorVpnService.EXTRA_SPLIT_MODE, settings.splitAppMode.key)
            putStringArrayListExtra(
                VectorVpnService.EXTRA_SPLIT_APPS,
                ArrayList(settings.selectedAppPackages)
            )
            putExtra(VectorVpnService.EXTRA_SINGBOX_CONFIG_PATH, configFile.absolutePath)
        }
        startForegroundService(intent)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VoltVectorApp(
    isConnected: Boolean,
    isConnecting: Boolean,
    settings: AppSettings,
    subscriptions: List<SubscriptionItem>,
    nodes: List<ServerNode>,
    onUpdateSettings: (AppSettings) -> Unit,
    onUpdateData: (List<SubscriptionItem>, List<ServerNode>) -> Unit,
    onToggleConnection: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var selectedTab by remember { mutableIntStateOf(0) }
    var showAddDialog by remember { mutableStateOf(false) }
    var isSubLoading by remember { mutableStateOf(false) }
    var isPinging by remember { mutableStateOf(false) }
    var subStatus by remember { mutableStateOf<String?>(null) }

    val tabs = listOf(
        NavTab("Главная", Icons.Rounded.Home),
        NavTab("Подписки", Icons.Rounded.Dns),
        NavTab("Маршруты", Icons.Rounded.AltRoute),
        NavTab("Анализ", Icons.Rounded.Analytics),
        NavTab("Настройки", Icons.Rounded.Settings)
    )

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_vector_tile),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp)
                        )
                        Text(
                            text = "Volt Vector",
                            fontWeight = FontWeight.Bold
                        )
                        AnimatedStatusDot(
                            isActive = isConnected,
                            isConnecting = isConnecting,
                            activeColor = MaterialTheme.colorScheme.tertiary,
                            connectingColor = MaterialTheme.colorScheme.primary,
                            idleColor = MaterialTheme.colorScheme.outlineVariant,
                            size = 8.dp
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            if (selectedTab == 1) {
                FloatingActionButton(
                    onClick = { showAddDialog = true },
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Добавить подписку")
                }
            }
        },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = {
                            Text(
                                text = tab.label,
                                fontSize = 10.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Clip
                            )
                        }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    val dir = if (targetState >= initialState) 1 else -1
                    hyperOsTabTransition(dir)
                },
                label = "mainTabTransition"
            ) { tab ->
                when (tab) {
                    0 -> HomeScreen(
                        isConnected = isConnected,
                        isConnecting = isConnecting,
                        settings = settings,
                        subscriptions = subscriptions,
                        nodes = nodes,
                        onUpdateSettings = onUpdateSettings,
                        onToggleConnection = onToggleConnection
                    )
                    1 -> SubscriptionsScreen(
                        subscriptions = subscriptions,
                        nodes = nodes,
                        isLoading = isSubLoading,
                        isPinging = isPinging,
                        statusMessage = subStatus,
                        showAddDialog = showAddDialog,
                        onDismissAddDialog = { showAddDialog = false },
                        onOpenAddDialog = { showAddDialog = true },
                        onAddSubscriptionUrl = { url, customName ->
                            scope.launch {
                                isSubLoading = true
                                subStatus = "Загружаем подписку..."
                                runCatching {
                                    SubscriptionParser.fetchFromUrl(
                                        url = url,
                                        customName = customName,
                                        sendHwid = settings.sendHwid,
                                        hwid = settings.hwid
                                    )
                                }.onSuccess { res ->
                                    onUpdateData(subscriptions + res.subscription, nodes + res.nodes)
                                    subStatus = "Добавлено: ${res.subscription.name} (${res.nodes.size} узлов)"
                                }.onFailure { err ->
                                    subStatus = "Ошибка: ${err.localizedMessage ?: "не удалось загрузить"}"
                                }
                                isSubLoading = false
                            }
                        },
                        onAddRawLinks = { raw, name ->
                            val subId = UUID.randomUUID().toString()
                            val parsed = SubscriptionParser.parseRawContent(raw, subId, name)
                            if (parsed.isEmpty()) {
                                subStatus = "Не найдено рабочих ссылок vless/vmess/trojan/ss/hy2"
                                VectorLogger.warn("SubParser", "Ручной импорт: 0 рабочих ссылок")
                            } else {
                                val newSub = SubscriptionItem(
                                    id = subId,
                                    name = name,
                                    url = "manual"
                                )
                                onUpdateData(subscriptions + newSub, nodes + parsed)
                                subStatus = "Импортировано ${parsed.size} узлов"
                                VectorLogger.info("SubParser", "Импортировано вручную ${parsed.size} узлов")
                            }
                        },
                        onRefreshSubscription = { sub ->
                            scope.launch {
                                isSubLoading = true
                                subStatus = "Обновляем ${sub.name}..."
                                runCatching {
                                    SubscriptionParser.fetchFromUrl(
                                        url = sub.url,
                                        customName = sub.name,
                                        sendHwid = settings.sendHwid,
                                        hwid = settings.hwid
                                    )
                                }.onSuccess { res ->
                                    val updatedSub = res.subscription.copy(
                                        id = sub.id,
                                        enabledInPool = sub.enabledInPool
                                    )
                                    val updatedNodes = res.nodes.map { it.copy(subscriptionId = sub.id) }
                                    val newSubs = subscriptions.map { if (it.id == sub.id) updatedSub else it }
                                    val newNodes = nodes.filterNot { it.subscriptionId == sub.id } + updatedNodes
                                    onUpdateData(newSubs, newNodes)
                                    subStatus = "Обновлено: ${updatedNodes.size} узлов"
                                }.onFailure { err ->
                                    subStatus = "Ошибка обновления: ${err.localizedMessage}"
                                }
                                isSubLoading = false
                            }
                        },
                        onToggleSubscription = { sub, enabled ->
                            val newSubs = subscriptions.map {
                                if (it.id == sub.id) it.copy(enabledInPool = enabled) else it
                            }
                            onUpdateData(newSubs, nodes)
                        },
                        onDeleteSubscription = { sub ->
                            onUpdateData(
                                subscriptions.filterNot { it.id == sub.id },
                                nodes.filterNot { it.subscriptionId == sub.id }
                            )
                            subStatus = "Удалена подписка ${sub.name}"
                        },
                        onPingAll = {
                            scope.launch {
                                isPinging = true
                                subStatus = "Проверяем задержку узлов..."
                                val updated = nodes.map { node ->
                                    async {
                                        val ping = SubscriptionParser.pingNode(node.host, node.port)
                                        node.copy(pingMs = ping)
                                    }
                                }.awaitAll()
                                onUpdateData(subscriptions, updated)
                                val alive = updated.count { it.pingMs > 0 }
                                subStatus = "Живых узлов: $alive из ${updated.size}"
                                VectorLogger.info("Ping", "Проверка завершена: живых $alive из ${updated.size}")
                                isPinging = false
                            }
                        }
                    )
                    2 -> RoutesScreen(
                        settings = settings,
                        onUpdateSettings = onUpdateSettings
                    )
                    3 -> AnalysisScreen(
                        isConnected = isConnected,
                        nodes = nodes
                    )
                    4 -> SettingsScreen(
                        settings = settings,
                        onUpdateSettings = onUpdateSettings
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeScreen(
    isConnected: Boolean,
    isConnecting: Boolean,
    settings: AppSettings,
    subscriptions: List<SubscriptionItem>,
    nodes: List<ServerNode>,
    onUpdateSettings: (AppSettings) -> Unit,
    onToggleConnection: () -> Unit
) {
    val enabledSubIds = subscriptions.filter { it.enabledInPool }.map { it.id }.toSet()
    val activePoolNodes = nodes.filter { it.subscriptionId in enabledSubIds && it.enabledInPool }
    val bestPing = activePoolNodes.mapNotNull { it.pingMs.takeIf { p -> p > 0 } }.minOrNull() ?: -1

    val arcItems = remember(activePoolNodes, bestPing) {
        buildList {
            add(
                ArcServerItem(
                    id = "AUTO_BEST",
                    title = "Авто-выбор (быстрейший)",
                    subtitle = if (activePoolNodes.isEmpty()) {
                        "Добавь подписки во вкладке «Подписки»"
                    } else {
                        "Объединённый пул • ${activePoolNodes.size} узлов"
                    },
                    pingMs = bestPing,
                    isAuto = true
                )
            )
            activePoolNodes.forEach { node ->
                add(
                    ArcServerItem(
                        id = node.id,
                        title = node.name,
                        subtitle = "${node.protocol} • ${node.subscriptionName}",
                        pingMs = node.pingMs,
                        isAuto = false
                    )
                )
            }
        }
    }

    val buttonColor by animateColorAsState(
        targetValue = when {
            isConnected -> MaterialTheme.colorScheme.primary
            isConnecting -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        },
        animationSpec = vectorSpring(),
        label = "connectColor"
    )
    val iconColor by animateColorAsState(
        targetValue = when {
            isConnected -> MaterialTheme.colorScheme.onPrimary
            isConnecting -> MaterialTheme.colorScheme.onPrimaryContainer
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = vectorSpring(),
        label = "iconColor"
    )
    val haloColor by animateColorAsState(
        targetValue = if (isConnected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
        animationSpec = tween(300),
        label = "haloColor"
    )
    val buttonScale by animateFloatAsState(
        targetValue = when {
            isConnected -> 1.05f
            isConnecting -> 1.02f
            else -> 1f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "connectScale"
    )
    val statusText = when {
        isConnecting -> "Подключаемся..."
        isConnected -> "Подключено"
        else -> "Отключено"
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Плавный Material 3 segmented pill переключатель режимов
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RoutingMode.entries.forEach { mode ->
                    val selected = settings.routingMode == mode
                    val chipBg by animateColorAsState(
                        targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        animationSpec = vectorSpring(),
                        label = "modeBg_${mode.key}"
                    )
                    val chipFg by animateColorAsState(
                        targetValue = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = tween(180),
                        label = "modeFg_${mode.key}"
                    )
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = chipBg,
                        modifier = Modifier
                            .weight(1f)
                            .bounceClick(haptic = settings.hapticsEnabled, scaleDown = 0.95f) {
                                onUpdateSettings(settings.copy(routingMode = mode))
                            }
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 9.dp, horizontal = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = chipFg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Box(
            modifier = Modifier.size(188.dp),
            contentAlignment = Alignment.Center
        ) {
            PulsingHaloRing(
                isActive = isConnected,
                isConnecting = isConnecting,
                accentColor = haloColor,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .size(136.dp)
                    .scale(buttonScale)
                    .clip(CircleShape)
                    .background(buttonColor.copy(alpha = 0.2f))
                    .padding(12.dp)
                    .clip(CircleShape)
                    .background(buttonColor)
                    .bounceClick(haptic = settings.hapticsEnabled, scaleDown = 0.91f) {
                        onToggleConnection()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PowerSettingsNew,
                    contentDescription = "Подключить",
                    tint = iconColor,
                    modifier = Modifier.size(48.dp)
                )
            }
        }

        AnimatedContent(
            targetState = statusText,
            transitionSpec = {
                (slideInVertically(vectorSpring()) { it / 2 } + fadeIn(tween(180))) togetherWith
                    (slideOutVertically(tween(140)) { -it / 2 } + fadeOut(tween(140)))
            },
            label = "statusText"
        ) { label ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AnimatedStatusDot(
                    isActive = isConnected,
                    isConnecting = isConnecting,
                    activeColor = MaterialTheme.colorScheme.tertiary,
                    connectingColor = MaterialTheme.colorScheme.primary,
                    idleColor = MaterialTheme.colorScheme.outlineVariant
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        AnimatedContent(
            targetState = settings.routingMode.hint,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
            label = "modeHint"
        ) { hint ->
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (bestPing > 0) {
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
            ) {
                Text(
                    text = "Пул: ${activePoolNodes.size} • лучший пинг $bestPing мс",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Выбор сервера (${arcItems.size})",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Medium
            )

            FilledTonalButton(
                onClick = {
                    val nextMode = if (settings.serverViewMode == ServerViewMode.ARC) {
                        ServerViewMode.LIST
                    } else {
                        ServerViewMode.ARC
                    }
                    onUpdateSettings(settings.copy(serverViewMode = nextMode))
                },
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(horizontal = 13.dp, vertical = 6.dp),
                modifier = Modifier.height(36.dp)
            ) {
                AnimatedContent(
                    targetState = settings.serverViewMode,
                    transitionSpec = {
                        (scaleIn(vectorSnappySpring()) + fadeIn(tween(150))) togetherWith
                            (scaleOut(tween(110)) + fadeOut(tween(110)))
                    },
                    label = "viewToggleLabel"
                ) { mode ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (mode == ServerViewMode.ARC) {
                                Icons.Rounded.ViewList
                            } else {
                                Icons.Rounded.TrackChanges
                            },
                            contentDescription = "Сменить вид",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (mode == ServerViewMode.ARC) "Список" else "Дуга",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }

        AnimatedContent(
            targetState = settings.serverViewMode,
            transitionSpec = {
                (scaleIn(initialScale = 0.94f, animationSpec = spring(0.78f, 360f)) + fadeIn(tween(220))) togetherWith
                    (scaleOut(targetScale = 0.96f, animationSpec = tween(160)) + fadeOut(tween(150)))
            },
            label = "serverViewToggle",
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(bottom = 10.dp)
        ) { viewMode ->
            if (viewMode == ServerViewMode.ARC) {
                ServerArcCarousel(
                    items = arcItems,
                    selectedId = settings.selectedNodeId,
                    hapticsEnabled = settings.hapticsEnabled,
                    onSelect = { item ->
                        onUpdateSettings(settings.copy(selectedNodeId = item.id))
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                ServerListCard(
                    items = arcItems,
                    selectedId = settings.selectedNodeId,
                    hapticsEnabled = settings.hapticsEnabled,
                    onSelect = { item ->
                        onUpdateSettings(settings.copy(selectedNodeId = item.id))
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}
