package com.voltage.vector.data

import android.os.Build
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.util.UUID

data class ParsedSubscriptionResult(
    val subscription: SubscriptionItem,
    val nodes: List<ServerNode>
)

object SubscriptionParser {

    suspend fun fetchFromUrl(
        url: String,
        customName: String? = null,
        sendHwid: Boolean = true,
        hwid: String = ""
    ): ParsedSubscriptionResult = withContext(Dispatchers.IO) {
        VectorLogger.info("SubParser", "Запрос подписки: ${url.take(50)}...")
        val connection = (URL(url.trim()).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12000
            readTimeout = 15000
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Happ/3.0.0 (Android; VoltVector)")
            setRequestProperty("Accept", "*/*")
            if (sendHwid && hwid.isNotBlank()) {
                setRequestProperty("x-hwid", hwid)
                setRequestProperty("x-device-os", "Android")
                setRequestProperty("x-ver-os", Build.VERSION.RELEASE ?: "14")
                setRequestProperty("x-device-model", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
            }
        }

        val code = connection.responseCode
        if (code !in 200..299) {
            VectorLogger.error("SubParser", "HTTP ошибка $code при загрузке подписки")
            throw IllegalStateException("Сервер вернул код HTTP $code")
        }

        val body = connection.inputStream.bufferedReader().use { it.readText() }
        val userInfo = connection.getHeaderField("subscription-userinfo")
            ?: connection.getHeaderField("Subscription-Userinfo")
        val headerTitle = connection.getHeaderField("profile-title")
            ?: connection.getHeaderField("Profile-Title")

        val resolvedName = customName?.takeIf { it.isNotBlank() }
            ?: decodeHeaderTitle(headerTitle)
            ?: runCatching { URL(url).host }.getOrNull()
            ?: "Подписка"

        val (usedBytes, totalBytes) = parseUserInfo(userInfo)
        val subId = UUID.randomUUID().toString()
        val nodes = parseRawContent(body, subId, resolvedName)

        if (nodes.isEmpty()) {
            VectorLogger.warn("SubParser", "Подписка '$resolvedName' не содержит поддерживаемых узлов")
            throw IllegalStateException("В подписке не найдено поддерживаемых серверов")
        }

        VectorLogger.info("SubParser", "Загружено ${nodes.size} узлов из '$resolvedName'")

        ParsedSubscriptionResult(
            subscription = SubscriptionItem(
                id = subId,
                name = resolvedName,
                url = url.trim(),
                updatedAt = System.currentTimeMillis(),
                enabledInPool = true,
                usedBytes = usedBytes,
                totalBytes = totalBytes
            ),
            nodes = nodes
        )
    }

    fun parseRawContent(content: String, subId: String, subName: String): List<ServerNode> {
        val trimmed = content.trim()
        val decodedText = if (!trimmed.contains("://") && trimmed.length > 16) {
            decodeBase64Flexible(trimmed) ?: trimmed
        } else {
            trimmed
        }

        val lines = decodedText
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.contains("://") }
            .toList()

        return lines.mapIndexedNotNull { index, line ->
            parseSingleUri(line, subId, subName, index + 1)
        }
    }

    private fun parseSingleUri(
        uriText: String,
        subId: String,
        subName: String,
        fallbackIndex: Int
    ): ServerNode? {
        return try {
            val lower = uriText.lowercase()
            when {
                lower.startsWith("vmess://") -> parseVmess(uriText, subId, subName, fallbackIndex)
                lower.startsWith("vless://") -> parseStandardUri(uriText, "VLESS", subId, subName, fallbackIndex)
                lower.startsWith("trojan://") -> parseStandardUri(uriText, "Trojan", subId, subName, fallbackIndex)
                lower.startsWith("hysteria2://") || lower.startsWith("hy2://") ->
                    parseStandardUri(uriText, "Hysteria2", subId, subName, fallbackIndex)
                lower.startsWith("ss://") -> parseShadowsocks(uriText, subId, subName, fallbackIndex)
                lower.startsWith("tuic://") -> parseStandardUri(uriText, "TUIC", subId, subName, fallbackIndex)
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseStandardUri(
        uriText: String,
        protocol: String,
        subId: String,
        subName: String,
        fallbackIndex: Int
    ): ServerNode? {
        val uri = URI(uriText)
        val host = uri.host ?: return null
        val port = if (uri.port > 0) uri.port else 443
        val rawFragment = uri.rawFragment
        val name = if (!rawFragment.isNullOrBlank()) {
            runCatching { URLDecoder.decode(rawFragment, "UTF-8") }.getOrDefault(rawFragment)
        } else {
            "$protocol #$fallbackIndex ($host)"
        }
        return ServerNode(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            protocol = protocol,
            host = host,
            port = port,
            rawUri = uriText,
            subscriptionId = subId,
            subscriptionName = subName
        )
    }

    private fun parseVmess(
        uriText: String,
        subId: String,
        subName: String,
        fallbackIndex: Int
    ): ServerNode? {
        val encoded = uriText.removePrefix("vmess://").removePrefix("VMESS://").trim()
        val jsonStr = decodeBase64Flexible(encoded) ?: return null
        val json = JSONObject(jsonStr)
        val host = json.optString("add").takeIf { it.isNotBlank() } ?: return null
        val port = json.optInt("port", 443)
        val name = json.optString("ps").takeIf { it.isNotBlank() } ?: "VMess #$fallbackIndex ($host)"
        return ServerNode(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            protocol = "VMess",
            host = host,
            port = port,
            rawUri = uriText,
            subscriptionId = subId,
            subscriptionName = subName
        )
    }

    private fun parseShadowsocks(
        uriText: String,
        subId: String,
        subName: String,
        fallbackIndex: Int
    ): ServerNode? {
        val withoutScheme = uriText.substringAfter("://")
        val fragment = withoutScheme.substringAfter("#", "")
        val mainPart = withoutScheme.substringBefore("#")
        val name = if (fragment.isNotBlank()) {
            runCatching { URLDecoder.decode(fragment, "UTF-8") }.getOrDefault(fragment)
        } else {
            "SS #$fallbackIndex"
        }

        val hostPort = if (mainPart.contains("@")) {
            mainPart.substringAfter("@").substringBefore("?")
        } else {
            val decoded = decodeBase64Flexible(mainPart.substringBefore("?")) ?: return null
            decoded.substringAfter("@")
        }

        val host = hostPort.substringBeforeLast(":").trim('[', ']')
        val port = hostPort.substringAfterLast(":").toIntOrNull() ?: 443
        if (host.isBlank()) return null

        return ServerNode(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            protocol = "Shadowsocks",
            host = host,
            port = port,
            rawUri = uriText,
            subscriptionId = subId,
            subscriptionName = subName
        )
    }

    suspend fun pingNode(host: String, port: Int, timeoutMs: Int = 2500): Int =
        withContext(Dispatchers.IO) {
            val start = System.currentTimeMillis()
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host, port), timeoutMs)
                }
                (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
            } catch (_: Exception) {
                -1
            }
        }

    private fun decodeHeaderTitle(header: String?): String? {
        if (header.isNullOrBlank()) return null
        return if (header.startsWith("base64:", ignoreCase = true)) {
            decodeBase64Flexible(header.substringAfter(":"))?.trim()
        } else {
            header.trim()
        }
    }

    private fun parseUserInfo(header: String?): Pair<Long, Long> {
        if (header.isNullOrBlank()) return -1L to -1L
        val map = header.split(";").mapNotNull { part ->
            val kv = part.trim().split("=")
            if (kv.size == 2) kv[0].lowercase() to (kv[1].toLongOrNull() ?: 0L) else null
        }.toMap()
        val used = (map["upload"] ?: 0L) + (map["download"] ?: 0L)
        val total = map["total"] ?: -1L
        return if (total > 0) used to total else -1L to -1L
    }

    private fun decodeBase64Flexible(input: String): String? {
        val cleaned = input.replace("\n", "").replace("\r", "").trim()
        val flagsList = listOf(
            Base64.DEFAULT,
            Base64.URL_SAFE or Base64.NO_WRAP,
            Base64.NO_PADDING or Base64.NO_WRAP
        )
        for (flags in flagsList) {
            val decoded = runCatching {
                String(Base64.decode(cleaned, flags), Charsets.UTF_8)
            }.getOrNull()
            if (!decoded.isNullOrBlank()) return decoded
        }
        return null
    }
}
