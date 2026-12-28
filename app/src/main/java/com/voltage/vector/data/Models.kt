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

enum class ServerViewMode(val key: String, val label: String) {
    ARC("arc", "Дуга"),
    LIST("list", "Список")
}

enum class SplitAppMode(val key: String, val label: String) {
    ALL("all", "Все приложения"),
    BYPASS("bypass", "Кроме выбранных"),
    ONLY("only", "Только выбранные")
}

enum class DomainRuleAction(val key: String, val label: String) {
    PROXY("proxy", "Прокси"),
    DIRECT("direct", "Напрямую"),
    BYEDPI("byedpi", "ByeDPI"),
    BLOCK("block", "Блок")
}

data class DomainRule(
    val id: String,
    val domain: String,
    val action: DomainRuleAction
)

enum class LogLevel(val label: String) {
    INFO("INFO"),
    WARN("WARN"),
    ERROR("ERROR")
}

data class LogEntry(
    val id: String,
    val timestamp: String,
    val level: LogLevel,
    val tag: String,
    val message: String
)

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

data class ServiceCheckItem(
    val id: String,
    val name: String,
    val url: String,
    val isCustom: Boolean = false
)

val DEFAULT_CHECK_SERVICES = listOf(
    ServiceCheckItem("chatgpt", "ChatGPT", "https://chatgpt.com/"),
    ServiceCheckItem("claude", "Claude", "https://claude.ai/"),
    ServiceCheckItem("gemini", "Gemini", "https://gemini.google.com/"),
    ServiceCheckItem("antigravity", "Antigravity", "https://antigravity.google/"),
    ServiceCheckItem("telegram", "Telegram", "https://t.me/"),
    ServiceCheckItem("youtube", "YouTube", "https://www.youtube.com/"),
    ServiceCheckItem("github", "GitHub", "https://github.com/"),
    ServiceCheckItem("tiktok", "TikTok", "https://www.tiktok.com/"),
    ServiceCheckItem("whatsapp", "WhatsApp", "https://web.whatsapp.com/")
)

data class AppSettings(
    val dynamicColor: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val hapticsEnabled: Boolean = true,
    val routingMode: RoutingMode = RoutingMode.AUTO,
    val serverViewMode: ServerViewMode = ServerViewMode.ARC,
    val sendHwid: Boolean = true,
    val hwid: String = "",
    val pingIntervalSec: Int = 180,
    val pingToleranceMs: Int = 80,
    val testUrl: String = "https://www.gstatic.com/generate_204",
    val mtu: Int = 1500,
    val tunStack: String = "mixed",
    val enableIpv6: Boolean = false,
    val bypassLan: Boolean = true,
    val dnsServer: String = "1.1.1.1",
    val byeDpiArgs: String = "--disorder 1 --split 1+s --tlsrec 1+s",
    val selectedNodeId: String = "AUTO_BEST",
    val splitAppMode: SplitAppMode = SplitAppMode.BYPASS,
    val selectedAppPackages: Set<String> = emptySet(),
    val domainRules: List<DomainRule> = emptyList(),
    val autoRuleSets: Set<String> = setOf("ru_direct", "youtube_byedpi"),
    val customServices: List<ServiceCheckItem> = emptyList()
)
