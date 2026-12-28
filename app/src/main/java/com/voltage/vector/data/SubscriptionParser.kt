package com.voltage.vector.data

import android.os.Build
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.util.UUID

data class ParsedSubscriptionResult(
    val subscription: SubscriptionItem,
    val nodes: List<ServerNode>
)

object SubscriptionParser {

    private data class FetchResponse(
        val code: Int,
        val body: String,
        val userInfo: String?,
        val headerTitle: String?
    )

    suspend fun fetchFromUrl(
        url: String,
        customName: String? = null,
        sendHwid: Boolean = true,
        hwid: String = ""
    ): ParsedSubscriptionResult = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim()
        val userAgents = listOf(
            "v2rayNG/1.9.16",
            "HiddifyNext/2.0.5 (android)",
            "Happ/2.4.0 (Android)"
        )

        var lastResponse: FetchResponse? = null
        var lastError: Exception? = null
        var bestResult: ParsedSubscriptionResult? = null
        var bestIsJson = true

        for (ua in userAgents) {
            try {
                VectorLogger.info("SubParser", "Запрос ($ua)...")
                val res = performHttpGet(cleanUrl, ua, sendHwid, hwid)
                lastResponse = res
                if (res.code !in 200..299) {
                    VectorLogger.warn("SubParser", "Код HTTP ${res.code} для $ua")
                    continue
                }

                val bodyTrim = res.body.trim()
                val isJsonBody = bodyTrim.startsWith("{") || bodyTrim.startsWith("[")
                val resolvedName = customName?.takeIf { it.isNotBlank() }
                    ?: decodeHeaderTitle(res.headerTitle)
                    ?: runCatching { URL(cleanUrl).host }.getOrNull()
                    ?: "Подписка"

                val subId = UUID.randomUUID().toString()
                val nodes = parseRawContent(res.body, subId, resolvedName)

                if (nodes.isNotEmpty()) {
                    val (usedBytes, totalBytes) = parseUserInfo(res.userInfo)
                    VectorLogger.info("SubParser", "Успешно ($ua): ${nodes.size} узлов для '$resolvedName'")
                    val candidate = ParsedSubscriptionResult(
                        subscription = SubscriptionItem(
                            id = subId,
                            name = resolvedName,
                            url = cleanUrl,
                            updatedAt = System.currentTimeMillis(),
                            enabledInPool = true,
                            usedBytes = usedBytes,
                            totalBytes = totalBytes
                        ),
                        nodes = nodes
                    )
                    val isBetter = when {
                        bestResult == null -> true
                        !isJsonBody && bestIsJson && candidate.nodes.size >= bestResult.nodes.size -> true
                        isJsonBody && !bestIsJson -> candidate.nodes.size > bestResult.nodes.size * 2
                        else -> candidate.nodes.size > bestResult.nodes.size
                    }
                    if (isBetter) {
                        bestResult = candidate
                        bestIsJson = isJsonBody
                    }
                    // Чистый список ссылок с >= 15 узлами берём сразу, не запрашивая тяжёлые JSON-балансировщики
                    if (!isJsonBody && candidate.nodes.size >= 15) {
                        return@withContext candidate
                    }
                } else {
                    val preview = bodyTrim.take(120).replace("\n", " ")
                    VectorLogger.warn("SubParser", "0 узлов ($ua). Ответ: $preview")
                }
            } catch (e: Exception) {
                lastError = e
                VectorLogger.warn("SubParser", "Сбой ($ua): ${e.localizedMessage}")
            }
        }

        if (bestResult != null) {
            return@withContext bestResult
        }

        val bodyPreview = lastResponse?.body?.trim().orEmpty()
        if (bodyPreview.startsWith("happ://crypt", ignoreCase = true)) {
            throw IllegalStateException("Сервер отдал закрытый формат happ://crypt. Выключи шифрование ссылки или используй обычную ссылку подписки.")
        }
        if (lastError != null && lastResponse == null) {
            throw lastError
        }
        throw IllegalStateException("В подписке не найдено поддерживаемых серверов (см. вкладку Анализ → Журнал)")
    }

    private fun performHttpGet(
        url: String,
        userAgent: String,
        sendHwid: Boolean,
        hwid: String
    ): FetchResponse {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12000
            readTimeout = 15000
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept", "*/*")
            if (sendHwid && hwid.isNotBlank()) {
                setRequestProperty("x-hwid", hwid)
                setRequestProperty("x-device-os", "Android")
                setRequestProperty("x-ver-os", Build.VERSION.RELEASE ?: "14")
                setRequestProperty("x-device-model", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
            }
        }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        return FetchResponse(
            code = code,
            body = body,
            userInfo = connection.getHeaderField("subscription-userinfo")
                ?: connection.getHeaderField("Subscription-Userinfo"),
            headerTitle = connection.getHeaderField("profile-title")
                ?: connection.getHeaderField("Profile-Title")
        )
    }

    fun parseRawContent(content: String, subId: String, subName: String): List<ServerNode> {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return emptyList()

        // 1. Попытка разобрать как sing-box / Xray JSON
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            val jsonNodes = parseJsonConfig(trimmed, subId, subName)
            if (jsonNodes.isNotEmpty()) return jsonNodes
        }

        // 2. Попытка разобрать как Clash YAML (proxies:)
        if (trimmed.contains("proxies:") && trimmed.contains("server:")) {
            val yamlNodes = parseClashYaml(trimmed, subId, subName)
            if (yamlNodes.isNotEmpty()) return yamlNodes
        }

        // 3. Обычные ссылки или Base64 (учитываем возможные #комментарии перед Base64)
        val nonCommentLines = trimmed.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .toList()

        val directLinks = nonCommentLines.mapIndexedNotNull { idx, line ->
            if (isSupportedScheme(line)) parseSingleUri(line, subId, subName, idx + 1) else null
        }.distinctBy { it.rawUri.substringBefore("#").trim() }
        if (directLinks.isNotEmpty()) return directLinks

        // 4. Декодируем Base64 из тела (склеиваем некомментированные строки)
        val base64Candidate = nonCommentLines.joinToString("")
        val decoded = decodeBase64Flexible(base64Candidate) ?: return emptyList()

        if (decoded.trim().startsWith("{") || decoded.trim().startsWith("[")) {
            val jsonNodes = parseJsonConfig(decoded.trim(), subId, subName)
            if (jsonNodes.isNotEmpty()) return jsonNodes
        }

        return decoded.lineSequence()
            .map { it.trim() }
            .filter { isSupportedScheme(it) }
            .mapIndexedNotNull { idx, line -> parseSingleUri(line, subId, subName, idx + 1) }
            .distinctBy { it.rawUri.substringBefore("#").trim() }
            .toList()
    }

    private fun isSupportedScheme(line: String): Boolean {
        val l = line.lowercase()
        return l.startsWith("vless://") ||
            l.startsWith("vmess://") ||
            l.startsWith("trojan://") ||
            l.startsWith("ss://") ||
            l.startsWith("hy2://") ||
            l.startsWith("hysteria2://") ||
            l.startsWith("tuic://")
    }

    private fun parseJsonConfig(jsonText: String, subId: String, subName: String): List<ServerNode> {
        val result = mutableListOf<ServerNode>()
        val supportedTypes = setOf("vless", "vmess", "trojan", "shadowsocks", "ss", "hysteria2", "hy2", "tuic")
        val internalTags = setOf(
            "proxy", "outbound", "main", "default", "direct", "block", "freedom", "blackhole",
            "bypass", "bridge", "relay", "fragment", "balancer", "dns", "dns-out", "socks",
            "http", "bsl", "vless", "vmess", "trojan", "shadowsocks", "ss", "hysteria2", "hy2",
            "tuic", "out", "in", "api", "metrics"
        )
        val seenKeys = mutableSetOf<String>()
        var duplicateCount = 0
        var internalSkipped = 0

        fun isInternalTag(rawTag: String): Boolean {
            val l = rawTag.trim().lowercase()
            return l in internalTags ||
                l.startsWith("cas-") ||
                l.startsWith("bridge") ||
                l.startsWith("bypass") ||
                l.startsWith("relay-") ||
                l.startsWith("frag") ||
                l.startsWith("dns")
        }

        fun buildOutboundKey(obj: JSONObject, rawType: String, server: String, port: Int): String {
            val settings = obj.optJSONObject("settings")
            val stream = obj.optJSONObject("streamSettings")
            val auth = obj.optString("uuid")
                .ifBlank { obj.optString("password") }
                .ifBlank { settings?.optJSONArray("vnext")?.optJSONObject(0)?.optJSONArray("users")?.optJSONObject(0)?.optString("id").orEmpty() }
                .ifBlank { settings?.optJSONArray("servers")?.optJSONObject(0)?.optString("password").orEmpty() }
            val network = obj.optJSONObject("transport")?.optString("type")
                ?.ifBlank { stream?.optString("network") }
                .orEmpty()
                .lowercase()
            val sni = obj.optJSONObject("tls")?.optString("server_name")
                ?.ifBlank { stream?.optJSONObject("realitySettings")?.optString("serverName") }
                ?.ifBlank { stream?.optJSONObject("tlsSettings")?.optString("serverName") }
                .orEmpty()
                .lowercase()
            val pathOrSvc = stream?.optJSONObject("grpcSettings")?.optString("serviceName")
                ?.ifBlank { stream.optJSONObject("wsSettings")?.optString("path") }
                ?.ifBlank { stream.optJSONObject("xhttpSettings")?.optString("path") }
                ?.ifBlank { stream.optJSONObject("httpupgradeSettings")?.optString("path") }
                ?.ifBlank { obj.optJSONObject("transport")?.optString("service_name") }
                ?.ifBlank { obj.optJSONObject("transport")?.optString("path") }
                .orEmpty()
            return "$rawType|${server.lowercase()}|$port|$auth|$network|$sni|$pathOrSvc"
        }

        fun extractOutbound(obj: JSONObject, parentName: String?, fallbackIndex: Int) {
            val rawType = (obj.optString("type").ifBlank { obj.optString("protocol") }).lowercase()
            if (rawType !in supportedTypes) return

            val ownTag = obj.optString("tag").ifBlank { obj.optString("remarks") }.trim()
            if (parentName.isNullOrBlank() && isInternalTag(ownTag)) {
                internalSkipped++
                return
            }

            val displayType = when (rawType) {
                "ss" -> "SHADOWSOCKS"
                "hy2" -> "HYSTERIA2"
                else -> rawType.uppercase()
            }

            val settings = obj.optJSONObject("settings")
            val server = obj.optString("server").ifBlank {
                settings?.optJSONArray("vnext")?.optJSONObject(0)?.optString("address").orEmpty()
            }.ifBlank {
                settings?.optJSONArray("servers")?.optJSONObject(0)?.optString("address").orEmpty()
            }.trim()
            if (server.isBlank()) return

            val port = obj.optInt("server_port", 0).takeIf { it > 0 }
                ?: settings?.optJSONArray("vnext")?.optJSONObject(0)?.optInt("port", 0)?.takeIf { it > 0 }
                ?: settings?.optJSONArray("servers")?.optJSONObject(0)?.optInt("port", 0)?.takeIf { it > 0 }
                ?: 443

            val key = buildOutboundKey(obj, rawType, server, port)
            if (!seenKeys.add(key)) {
                duplicateCount++
                return
            }

            val tag = when {
                !parentName.isNullOrBlank() -> parentName
                ownTag.isNotBlank() && !isInternalTag(ownTag) && !ownTag.lowercase().startsWith("node_") -> ownTag
                else -> "$displayType #${fallbackIndex + 1} ($server)"
            }

            result.add(
                ServerNode(
                    id = UUID.randomUUID().toString(),
                    name = tag.trim(),
                    protocol = displayType,
                    host = server,
                    port = port,
                    rawUri = obj.toString(),
                    subscriptionId = subId,
                    subscriptionName = subName
                )
            )
        }

        try {
            if (jsonText.startsWith("[")) {
                val arr = JSONArray(jsonText)
                for (i in 0 until arr.length()) {
                    val elem = arr.optJSONObject(i) ?: continue
                    val nestedOutbounds = elem.optJSONArray("outbounds")
                    if (nestedOutbounds != null) {
                        val profileName = elem.optString("remarks")
                            .ifBlank { elem.optString("tag") }
                            .ifBlank { elem.optString("name") }
                            .takeIf { it.isNotBlank() }
                        val proxyObjs = buildList {
                            for (j in 0 until nestedOutbounds.length()) {
                                val ob = nestedOutbounds.optJSONObject(j) ?: continue
                                val rawType = (ob.optString("type").ifBlank { ob.optString("protocol") }).lowercase()
                                if (rawType !in supportedTypes) continue
                                val obTag = ob.optString("tag").trim()
                                // Пропускаем служебные прокси-узлы цепочек (bypass/bridge/cas-*/bsl)
                                if (isInternalTag(obTag) && obTag.lowercase() != "proxy" && obTag.lowercase() != "main" && obTag.lowercase() != "default" && obTag.lowercase() != "out") {
                                    internalSkipped++
                                    continue
                                }
                                add(ob)
                            }
                        }
                        // Берём только 1 основной outbound на профиль (не распаковываем балансировщики «Автовыбор» в десятки IP-клонов)
                        val primary = proxyObjs.firstOrNull { ob ->
                            val t = ob.optString("tag").lowercase()
                            t == "proxy" || t == "main" || t == "default" || t == "out"
                        } ?: proxyObjs.firstOrNull()
                        if (primary != null && profileName != null) {
                            extractOutbound(primary, profileName, i)
                        }
                    } else {
                        extractOutbound(elem, null, i)
                    }
                }
            } else {
                val outbounds = JSONObject(jsonText).optJSONArray("outbounds") ?: return emptyList()
                for (i in 0 until outbounds.length()) {
                    val obj = outbounds.optJSONObject(i) ?: continue
                    extractOutbound(obj, null, i)
                }
            }
            if (duplicateCount > 0 || internalSkipped > 0) {
                VectorLogger.info(
                    "SubParser",
                    "Очистка '$subName': оставлено ${result.size}, дублей=$duplicateCount, служебных=$internalSkipped"
                )
            }
        } catch (e: Exception) {
            VectorLogger.warn("SubParser", "Ошибка JSON-подписки: ${e.message}")
        }
        return result
    }

    private fun parseClashYaml(yaml: String, subId: String, subName: String): List<ServerNode> {
        val result = mutableListOf<ServerNode>()
        val nameRegex = Regex("""name:\s*["']?([^,"'\n}]+)["']?""")
        val typeRegex = Regex("""type:\s*["']?([^,"'\n}]+)["']?""")
        val serverRegex = Regex("""server:\s*["']?([^,"'\n}]+)["']?""")
        val portRegex = Regex("""port:\s*(\d+)""")

        val afterProxies = yaml.substringAfter("proxies:")
        val nextSectionIdx = Regex("""(?m)^[a-zA-Z0-9_-]+:""").find(afterProxies)?.range?.first
        val proxiesSection = if (nextSectionIdx != null) afterProxies.substring(0, nextSectionIdx) else afterProxies

        val blocks = proxiesSection.split(Regex("""(?m)^\s*-\s+"""))
        blocks.drop(1).forEachIndexed { idx, block ->
            val server = serverRegex.find(block)?.groupValues?.get(1)?.trim() ?: return@forEachIndexed
            val port = portRegex.find(block)?.groupValues?.get(1)?.toIntOrNull() ?: 443
            val type = typeRegex.find(block)?.groupValues?.get(1)?.trim()?.uppercase() ?: "PROXY"
            val name = nameRegex.find(block)?.groupValues?.get(1)?.trim() ?: "$type #${idx + 1}"
            result.add(
                ServerNode(
                    id = UUID.randomUUID().toString(),
                    name = name,
                    protocol = type,
                    host = server,
                    port = port,
                    rawUri = block.trim(),
                    subscriptionId = subId,
                    subscriptionName = subName
                )
            )
        }
        return result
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
        } catch (e: Exception) {
            VectorLogger.warn("SubParser", "Пропущена ссылка #$fallbackIndex: ${e.message ?: "неверный формат"}")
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
        val afterScheme = uriText.substringAfter("://", "")
        if (afterScheme.isBlank()) return null

        val rawFragment = afterScheme.substringAfter("#", "")
        val withoutFrag = afterScheme.substringBefore("#")
        val authority = withoutFrag.substringBefore("?").substringBefore("/")
        val hostPort = authority.substringAfterLast("@")
        if (hostPort.isBlank()) return null

        val host: String
        val port: Int
        if (hostPort.startsWith("[")) {
            val closeIdx = hostPort.indexOf(']')
            if (closeIdx <= 1) return null
            host = hostPort.substring(1, closeIdx)
            val rest = hostPort.substring(closeIdx + 1)
            port = if (rest.startsWith(":")) {
                rest.substring(1).toIntOrNull()?.takeIf { it in 1..65535 } ?: 443
            } else {
                443
            }
        } else {
            val colonIdx = hostPort.lastIndexOf(':')
            if (colonIdx > 0) {
                host = hostPort.substring(0, colonIdx).trim()
                port = hostPort.substring(colonIdx + 1).toIntOrNull()?.takeIf { it in 1..65535 } ?: 443
            } else {
                host = hostPort.trim()
                port = 443
            }
        }
        if (host.isBlank()) return null

        val name = if (rawFragment.isNotBlank()) {
            runCatching { URLDecoder.decode(rawFragment.replace("+", "%2B"), "UTF-8") }.getOrDefault(rawFragment)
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
        val encoded = uriText.substringAfter("://").substringBefore("#").trim()
        val jsonStr = decodeBase64Flexible(encoded) ?: return null
        val json = JSONObject(jsonStr)
        val host = json.optString("add").takeIf { it.isNotBlank() } ?: return null
        val port = json.optInt("port", 443).takeIf { it in 1..65535 } ?: 443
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

        val hostPort = (if (mainPart.contains("@")) {
            mainPart.substringAfter("@").substringBefore("?")
        } else {
            val decoded = decodeBase64Flexible(mainPart.substringBefore("?")) ?: return null
            decoded.substringAfter("@")
        }).trimEnd('/')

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
        val cleaned = input.replace(Regex("\\s+"), "")
        val padded = when (cleaned.length % 4) {
            2 -> "$cleaned=="
            3 -> "$cleaned="
            else -> cleaned
        }
        val flagsList = listOf(
            Base64.DEFAULT,
            Base64.URL_SAFE or Base64.NO_WRAP,
            Base64.NO_PADDING or Base64.NO_WRAP
        )
        for (flags in flagsList) {
            val decoded = runCatching {
                String(Base64.decode(padded, flags), Charsets.UTF_8)
            }.getOrNull()
            if (!decoded.isNullOrBlank()) return decoded
        }
        return null
    }
}
