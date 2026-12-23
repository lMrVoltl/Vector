package com.voltage.vector.data

enum class RoutingMode(val key: String, val label: String, val hint: String) {
    AUTO("auto", "Авто-пул", "Умный выбор лучшего сервера из всех подписок"),
    HYBRID("hybrid", "Гибрид", "DPI-обход напрямую + прокси-пул для IP-блокировок"),
    BYEDPI("byedpi", "ByeDPI", "Только локальный обход DPI без серверов")
}

enum class ThemeMode(val key: String, val label: String) {
    SYSTEM("system", "Системная"),
    DARK("dark", "Тёмная"),
    LIGHT("light", "Светлая")
}

data class SubscriptionItem(
    val id: String,
    val name: String,
    val url: String,
    val updatedAt: Long = System.currentTimeMillis(),
    val enabledInPool: Boolean = true,
    val usedBytes: Long = -1L,
    val totalBytes: Long = -1L
)

data class ServerNode(
    val id: String,
    val name: String,
    val protocol: String,
    val host: String,
    val port: Int,
    val rawUri: String,
    val subscriptionId: String,
    val subscriptionName: String,
    val pingMs: Int = -1,
    val enabledInPool: Boolean = true
)

data class AppSettings(
    val dynamicColor: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val hapticsEnabled: Boolean = true,
    val routingMode: RoutingMode = RoutingMode.AUTO,
    val pingIntervalSec: Int = 180,
    val pingToleranceMs: Int = 80,
    val testUrl: String = "https://www.gstatic.com/generate_204",
    val mtu: Int = 1500,
    val tunStack: String = "mixed",
    val enableIpv6: Boolean = false,
    val bypassLan: Boolean = true,
    val dnsServer: String = "1.1.1.1",
    val byeDpiArgs: String = "--split 1 --disorder 1 --auto=torst",
    val selectedNodeId: String = "AUTO_BEST"
)
