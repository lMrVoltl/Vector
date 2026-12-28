package com.voltage.vector.data

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder

object SingBoxConfigBuilder {

    data class BuildResult(
        val json: String,
        val validNodeCount: Int,
        val skippedNodeCount: Int,
        val warnings: List<String>
    )

    private data class ParsedUri(
        val scheme: String,
        val userInfo: String,
        val host: String,
        val port: Int,
        val query: Map<String, String>,
        val fragment: String
    )

    private val UNSUPPORTED_TRANSPORTS = setOf("xhttp", "splithttp", "kcp", "mkcp")

    private val ADS_BLOCK_DOMAINS = listOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "google-analytics.com",
        "app-measurement.com",
        "adservice.google.com",
        "ads.youtube.com",
        "an.yandex.ru",
        "mc.yandex.ru",
        "adfox.ru",
        "ads.vk.com",
        "top-fwz1.mail.ru",
        "adnxs.com",
        "taboola.com",
        "outbrain.com",
        "criteo.com"
    )

    private val BANKS_DIRECT_DOMAINS = listOf(
        "sberbank.ru",
        "online.sberbank.ru",
        "tbank.ru",
        "tinkoff.ru",
        "alfabank.ru",
        "vtb.ru",
        "gosuslugi.ru",
        "nalog.gov.ru",
        "ozon.ru",
        "wildberries.ru"
    )

    private val RU_DIRECT_SUFFIXES = listOf(".ru", ".xn--p1ai", ".su")

    private val YOUTUBE_BYEDPI_DOMAINS = listOf(
        "youtube.com",
        "youtu.be",
        "yt.be",
        "googlevideo.com",
        "ytimg.com",
        "ggpht.com",
        "youtubei.googleapis.com",
        "youtube-nocookie.com",
        "youtubekids.com",
        "jnn-pa.googleapis.com",
        "gvt1.com",
        "gvt2.com",
        "discord.com",
        "discord.gg",
        "discordapp.com",
        "discordapp.net",
        "discord.media"
    )

    fun buildConfigJson(
        settings: AppSettings,
        nodes: List<ServerNode>
    ): String = buildConfig(settings, nodes).json

    fun buildConfig(
        settings: AppSettings,
        nodes: List<ServerNode>
    ): BuildResult {
        val outbounds = JSONArray()
        val nodeTags = mutableListOf<String>()
        val nodeDomains = linkedSetOf<String>()
        val nodeIps = linkedSetOf<String>()
        val warnings = mutableListOf<String>()
        var skippedCount = 0
        var selectedTag: String? = null
        var selectedOutboundObj: JSONObject? = null
        var firstOutboundObj: JSONObject? = null

        nodes.forEachIndexed { idx, node ->
            val tag = "node_$idx"
            val outboundObj = convertNodeToOutbound(node, tag)
            if (outboundObj != null) {
                outbounds.put(outboundObj)
                nodeTags.add(tag)
                if (firstOutboundObj == null) firstOutboundObj = outboundObj
                val srv = outboundObj.optString("server").trim().lowercase()
                if (srv.isNotBlank()) {
                    if (isIpAddress(srv)) {
                        if (!srv.contains(":")) nodeIps.add("$srv/32")
                    } else {
                        nodeDomains.add(srv)
                    }
                }
                if (node.id == settings.selectedNodeId) {
                    selectedTag = tag
                    selectedOutboundObj = outboundObj
                }
            } else {
                skippedCount++
                if (warnings.size < 10) {
                    val lower = node.rawUri.lowercase()
                    val reason = when {
                        "type=xhttp" in lower || "\"network\":\"xhttp\"" in lower -> "транспорт xhttp не поддерживается sing-box v1.10.7"
                        "type=splithttp" in lower || "\"network\":\"splithttp\"" in lower -> "транспорт splithttp не поддерживается sing-box v1.10.7"
                        "type=kcp" in lower || "type=mkcp" in lower -> "транспорт kcp не поддерживается"
                        else -> "неподдерживаемый или битый формат"
                    }
                    warnings.add("Пропущен узел '${node.name}' (${node.protocol}): $reason")
                }
            }
        }

        val hasNodes = nodeTags.isNotEmpty()
        if (hasNodes) {
            if (settings.selectedNodeId == "AUTO_BEST" || selectedTag == null) {
                outbounds.put(JSONObject().apply {
                    put("type", "urltest")
                    put("tag", "proxy")
                    put("outbounds", JSONArray(nodeTags))
                    put("url", settings.testUrl.ifBlank { "https://www.gstatic.com/generate_204" })
                    put("interval", "${settings.pingIntervalSec.coerceAtLeast(30)}s")
                    put("tolerance", settings.pingToleranceMs.coerceAtLeast(20))
                })
            } else {
                outbounds.put(JSONObject().apply {
                    put("type", "selector")
                    put("tag", "proxy")
                    put("outbounds", JSONArray(nodeTags))
                    put("default", selectedTag)
                })
            }
        }

        if (settings.routingMode == RoutingMode.HYBRID || settings.routingMode == RoutingMode.BYEDPI) {
            outbounds.put(JSONObject().apply {
                put("type", "socks")
                put("tag", "byedpi")
                put("server", "127.0.0.1")
                put("server_port", 1080)
                put("version", "5")
            })
        }

        outbounds.put(JSONObject().apply {
            put("type", "direct")
            put("tag", "direct")
        })
        outbounds.put(JSONObject().apply {
            put("type", "block")
            put("tag", "block")
        })
        outbounds.put(JSONObject().apply {
            put("type", "dns")
            put("tag", "dns-out")
        })

        val finalOutbound = when {
            settings.routingMode == RoutingMode.BYEDPI -> "byedpi"
            hasNodes -> "proxy"
            else -> "direct"
        }

        val dnsRaw = settings.dnsServer.trim().ifBlank { "1.1.1.1" }
        val remoteDnsAddress = resolveRemoteDnsAddress(dnsRaw)
        val remoteDnsHost = extractDnsHost(remoteDnsAddress)
        val needsAddressResolver = remoteDnsHost.isNotBlank() && !isIpAddress(remoteDnsHost)

        val normalizedUserRules = settings.domainRules
            .mapNotNull { rule ->
                val clean = normalizeDomain(rule.domain)
                if (clean.isBlank()) null else rule.copy(domain = clean)
            }
        val groupedUserRules = normalizedUserRules.groupBy { it.action }

        val dnsRules = JSONArray().apply {
            // Разрываем DNS-петлю: домены самих VPN-серверов резолвим напрямую
            put(JSONObject().apply {
                put("outbound", "any")
                put("server", "dns_direct")
            })
            if (nodeDomains.isNotEmpty()) {
                put(JSONObject().apply {
                    put("domain", JSONArray(nodeDomains.toList()))
                    put("server", "dns_direct")
                })
            }

            // Пользовательские правила имеют приоритет над автосписками
            groupedUserRules[DomainRuleAction.DIRECT]?.takeIf { it.isNotEmpty() }?.let { list ->
                put(JSONObject().apply {
                    put("domain_suffix", JSONArray(list.map { it.domain }))
                    put("server", "dns_direct")
                })
            }
            groupedUserRules[DomainRuleAction.PROXY]?.takeIf { it.isNotEmpty() }?.let { list ->
                put(JSONObject().apply {
                    put("domain_suffix", JSONArray(list.map { it.domain }))
                    put("server", "dns_remote")
                })
            }

            if ("ru_direct" in settings.autoRuleSets) {
                put(JSONObject().apply {
                    put("domain_suffix", JSONArray(RU_DIRECT_SUFFIXES))
                    put("server", "dns_direct")
                })
            }
            if ("banks_direct" in settings.autoRuleSets) {
                put(JSONObject().apply {
                    put("domain_suffix", JSONArray(BANKS_DIRECT_DOMAINS))
                    put("server", "dns_direct")
                })
            }
        }

        val dnsObj = JSONObject().apply {
            put("servers", JSONArray().apply {
                put(JSONObject().apply {
                    put("tag", "dns_remote")
                    put("address", remoteDnsAddress)
                    put("detour", finalOutbound)
                    if (needsAddressResolver) {
                        put("address_resolver", "dns_direct")
                    }
                })
                put(JSONObject().apply {
                    put("tag", "dns_direct")
                    put("address", "77.88.8.8")
                    put("detour", "direct")
                })
            })
            put("rules", dnsRules)
            put("final", "dns_remote")
            put("independent_cache", true)
            put("strategy", if (settings.enableIpv6) "prefer_ipv4" else "ipv4_only")
        }

        val inbounds = JSONArray().apply {
            put(JSONObject().apply {
                put("type", "socks")
                put("tag", "socks-in")
                put("listen", "127.0.0.1")
                put("listen_port", 10808)
                put("tcp_fast_open", false)
                put("tcp_multi_path", false)
                put("sniff", true)
                put("sniff_override_destination", true)
            })
        }

        val rules = JSONArray().apply {
            put(JSONObject().apply {
                put("protocol", "dns")
                put("outbound", "dns-out")
            })
            put(JSONObject().apply {
                put("port", 53)
                put("outbound", "dns-out")
            })

            if (settings.bypassLan) {
                put(JSONObject().apply {
                    put("ip_is_private", true)
                    put("outbound", "direct")
                })
            }

            if (!settings.enableIpv6) {
                // Предотвращаем утечку IPv6 мимо туннеля на dual-stack операторах
                put(JSONObject().apply {
                    put("ip_cidr", JSONArray(listOf("::/0")))
                    put("outbound", "block")
                })
            }

            // Никогда не заворачиваем адреса самих VPN-узлов обратно в прокси
            if (nodeDomains.isNotEmpty()) {
                put(JSONObject().apply {
                    put("domain", JSONArray(nodeDomains.toList()))
                    put("outbound", "direct")
                })
            }
            if (nodeIps.isNotEmpty()) {
                put(JSONObject().apply {
                    put("ip_cidr", JSONArray(nodeIps.toList()))
                    put("outbound", "direct")
                })
            }

            // Пользовательские правила обрабатываются ДО автосписков
            groupedUserRules.forEach { (action, list) ->
                val domains = JSONArray(list.map { it.domain })
                if (action == DomainRuleAction.BYEDPI && settings.routingMode != RoutingMode.AUTO) {
                    put(JSONObject().apply {
                        put("domain_suffix", domains)
                        put("network", "udp")
                        put("port", 443)
                        put("outbound", "block")
                    })
                    put(JSONObject().apply {
                        put("domain_suffix", JSONArray(list.map { it.domain }))
                        put("protocol", "quic")
                        put("outbound", "block")
                    })
                    put(JSONObject().apply {
                        put("domain_suffix", JSONArray(list.map { it.domain }))
                        put("network", "tcp")
                        put("outbound", "byedpi")
                    })
                } else {
                    val targetOut = when (action) {
                        DomainRuleAction.PROXY -> if (hasNodes) "proxy" else "direct"
                        DomainRuleAction.DIRECT -> "direct"
                        DomainRuleAction.BYEDPI -> "direct"
                        DomainRuleAction.BLOCK -> "block"
                    }
                    put(JSONObject().apply {
                        put("domain_suffix", domains)
                        put("outbound", targetOut)
                    })
                }
            }

            if ("ads_block" in settings.autoRuleSets) {
                put(JSONObject().apply {
                    put("domain_suffix", JSONArray(ADS_BLOCK_DOMAINS))
                    put("outbound", "block")
                })
            }
            if ("banks_direct" in settings.autoRuleSets) {
                put(JSONObject().apply {
                    put("domain_suffix", JSONArray(BANKS_DIRECT_DOMAINS))
                    put("outbound", "direct")
                })
            }
            if ("ru_direct" in settings.autoRuleSets) {
                put(JSONObject().apply {
                    put("domain_suffix", JSONArray(RU_DIRECT_SUFFIXES))
                    put("outbound", "direct")
                })
            }
            if ("youtube_byedpi" in settings.autoRuleSets && settings.routingMode == RoutingMode.HYBRID) {
                // Блокируем QUIC (UDP:443), чтобы YouTube/Discord сразу переключились на TCP для ByeDPI
                put(JSONObject().apply {
                    put("domain_suffix", JSONArray(YOUTUBE_BYEDPI_DOMAINS))
                    put("network", "udp")
                    put("port", 443)
                    put("outbound", "block")
                })
                put(JSONObject().apply {
                    put("domain_suffix", JSONArray(YOUTUBE_BYEDPI_DOMAINS))
                    put("protocol", "quic")
                    put("outbound", "block")
                })
                put(JSONObject().apply {
                    put("domain_suffix", JSONArray(YOUTUBE_BYEDPI_DOMAINS))
                    put("network", "tcp")
                    put("outbound", "byedpi")
                })
            }
            if (settings.routingMode == RoutingMode.BYEDPI) {
                // В режиме ByeDPI режем QUIC и пускаем прочий UDP напрямую (в ciadpi идёт только TCP)
                put(JSONObject().apply {
                    put("protocol", "quic")
                    put("outbound", "block")
                })
                put(JSONObject().apply {
                    put("network", "udp")
                    put("port", 443)
                    put("outbound", "block")
                })
                put(JSONObject().apply {
                    put("network", "udp")
                    put("outbound", "direct")
                })
            }
        }

        val root = JSONObject().apply {
            put("log", JSONObject().apply {
                put("level", "info")
                put("timestamp", false)
            })
            put("dns", dnsObj)
            put("inbounds", inbounds)
            put("outbounds", outbounds)
            put("route", JSONObject().apply {
                put("rules", rules)
                put("final", finalOutbound)
                put("auto_detect_interface", false)
            })
        }

        val sampleObj = selectedOutboundObj ?: firstOutboundObj
        val debugInfo = sampleObj?.let { summarizeOutbound(it) }
            ?: "dns=$remoteDnsAddress, directBypass=${nodeDomains.size}d/${nodeIps.size}ip"
        warnings.add(0, "Профиль: $debugInfo | dns=$remoteDnsAddress | bypass=${nodeDomains.size}d/${nodeIps.size}ip")

        return BuildResult(
            json = root.toString(2),
            validNodeCount = nodeTags.size,
            skippedNodeCount = skippedCount,
            warnings = warnings
        )
    }

    private fun summarizeOutbound(obj: JSONObject): String {
        val type = obj.optString("type")
        val port = obj.optInt("server_port", 0)
        val flow = obj.optString("flow").ifBlank { "none" }
        val tls = obj.optJSONObject("tls")
        val tlsOn = tls?.optBoolean("enabled") == true
        val sni = tls?.optString("server_name").orEmpty().ifBlank { "none" }
        val fp = tls?.optJSONObject("utls")?.optString("fingerprint").orEmpty().ifBlank { "none" }
        val insecure = tls?.optBoolean("insecure") == true
        val alpn = tls?.optJSONArray("alpn")?.let { arr ->
            (0 until arr.length()).joinToString(",") { arr.optString(it) }
        }.orEmpty().ifBlank { "none" }
        val reality = tls?.optJSONObject("reality")
        val realityOn = reality?.optBoolean("enabled") == true
        val pbkLen = reality?.optString("public_key")?.length ?: 0
        val sidLen = reality?.optString("short_id")?.length ?: 0
        val net = obj.optJSONObject("transport")?.optString("type").orEmpty().ifBlank { "tcp" }
        val xudp = obj.optString("packet_encoding").ifBlank { "none" }
        return "$type:$port net=$net tls=$tlsOn reality=$realityOn(pbk=$pbkLen,sid=$sidLen) sni=$sni fp=$fp alpn=$alpn flow=$flow insecure=$insecure pe=$xudp"
    }

    private fun resolveRemoteDnsAddress(raw: String): String {
        val clean = raw.trim()
        if (clean.contains("://")) return clean
        return when (clean) {
            "1.1.1.1", "1.0.0.1",
            "8.8.8.8", "8.8.4.4",
            "9.9.9.9",
            "94.140.14.14", "94.140.15.15" -> "https://$clean/dns-query"
            else -> "tcp://$clean"
        }
    }

    private fun normalizeDomain(raw: String): String {
        return raw.trim()
            .lowercase()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
            .substringBefore("?")
            .substringBefore("#")
            .substringBefore(":")
            .trim()
    }

    private fun extractDnsHost(address: String): String {
        val withoutScheme = if (address.contains("://")) address.substringAfter("://") else address
        val authority = withoutScheme.substringBefore("/").substringBefore("?")
        return if (authority.startsWith("[")) {
            authority.substringAfter("[").substringBefore("]")
        } else {
            authority.substringBefore(":")
        }.trim()
    }

    private fun isIpAddress(host: String): Boolean {
        if (host.contains(":")) return true
        val parts = host.split(".")
        return parts.size == 4 && parts.all { p -> p.toIntOrNull()?.let { it in 0..255 } == true }
    }

    private fun parseUriFlexible(raw: String, defaultPort: Int = 443): ParsedUri? {
        val trimmed = raw.trim()
        val schemeIdx = trimmed.indexOf("://")
        if (schemeIdx <= 0) return null
        val scheme = trimmed.substring(0, schemeIdx).lowercase()

        val afterScheme = trimmed.substring(schemeIdx + 3)
        val fragment = afterScheme.substringAfter("#", "")
        val withoutFrag = afterScheme.substringBefore("#")
        val rawQuery = withoutFrag.substringAfter("?", "")
        val authorityAndPath = withoutFrag.substringBefore("?")
        val authority = authorityAndPath.substringBefore("/")

        val atIdx = authority.lastIndexOf('@')
        val rawUserInfo = if (atIdx >= 0) authority.substring(0, atIdx) else ""
        val hostPort = if (atIdx >= 0) authority.substring(atIdx + 1) else authority
        if (hostPort.isBlank()) return null

        val host: String
        val port: Int
        if (hostPort.startsWith("[")) {
            val closeIdx = hostPort.indexOf(']')
            if (closeIdx <= 1) return null
            host = hostPort.substring(1, closeIdx)
            val rest = hostPort.substring(closeIdx + 1)
            port = if (rest.startsWith(":")) {
                rest.substring(1).toIntOrNull()?.takeIf { it in 1..65535 } ?: defaultPort
            } else {
                defaultPort
            }
        } else {
            val colonIdx = hostPort.lastIndexOf(':')
            if (colonIdx > 0) {
                host = hostPort.substring(0, colonIdx).trim()
                port = hostPort.substring(colonIdx + 1).toIntOrNull()?.takeIf { it in 1..65535 } ?: defaultPort
            } else {
                host = hostPort.trim()
                port = defaultPort
            }
        }

        if (host.isBlank()) return null
        val decodedUser = safeUrlDecode(rawUserInfo)
        return ParsedUri(
            scheme = scheme,
            userInfo = decodedUser,
            host = host,
            port = port,
            query = parseQuery(rawQuery),
            fragment = safeUrlDecode(fragment)
        )
    }

    private fun safeUrlDecode(value: String): String {
        if (value.isEmpty()) return value
        return runCatching { URLDecoder.decode(value.replace("+", "%2B"), "UTF-8") }.getOrDefault(value)
    }

    private fun convertNodeToOutbound(node: ServerNode, tag: String): JSONObject? {
        val raw = node.rawUri.trim()
        return try {
            when {
                raw.startsWith("{") -> parseJsonOutbound(raw, tag)
                raw.startsWith("vless://", true) -> parseVless(raw, tag)
                raw.startsWith("trojan://", true) -> parseTrojan(raw, tag)
                raw.startsWith("vmess://", true) -> parseVmess(raw, tag)
                raw.startsWith("ss://", true) -> parseShadowsocks(raw, tag)
                raw.startsWith("hy2://", true) || raw.startsWith("hysteria2://", true) -> parseHysteria2(raw, tag)
                raw.startsWith("tuic://", true) -> parseTuic(raw, tag)
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseJsonOutbound(raw: String, tag: String): JSONObject? {
        val obj = JSONObject(raw)
        val type = obj.optString("type").lowercase()
        val server = obj.optString("server")
        val serverPort = obj.optInt("server_port", 0)

        // Если это уже корректный sing-box outbound
        val supportedSingBoxTypes = setOf("vless", "vmess", "trojan", "shadowsocks", "hysteria2", "tuic")
        if (type in supportedSingBoxTypes && server.isNotBlank() && serverPort in 1..65535) {
            if (type == "vless") {
                val tls = obj.optJSONObject("tls")
                val reality = tls?.optJSONObject("reality")
                if (reality?.optBoolean("enabled") == true && reality.optString("public_key").isBlank()) {
                    return null
                }
            }
            return JSONObject(obj.toString()).apply { put("tag", tag) }
        }

        // Если это Xray JSON outbound (protocol + settings + streamSettings) — конвертируем в sing-box
        val protocol = obj.optString("protocol").lowercase()
        if (protocol !in supportedSingBoxTypes) return null
        return convertXrayOutbound(obj, protocol, tag)
    }

    private fun convertXrayOutbound(obj: JSONObject, protocol: String, tag: String): JSONObject? {
        val settings = obj.optJSONObject("settings") ?: return null
        val stream = obj.optJSONObject("streamSettings") ?: JSONObject()
        val network = stream.optString("network", "tcp").lowercase()
        if (network in UNSUPPORTED_TRANSPORTS) return null

        val security = stream.optString("security", "none").lowercase()
        val tlsObj = when (security) {
            "tls" -> {
                val ts = stream.optJSONObject("tlsSettings") ?: JSONObject()
                JSONObject().apply {
                    put("enabled", true)
                    ts.optString("serverName").takeIf { it.isNotBlank() }?.let { put("server_name", it) }
                    if (ts.optBoolean("allowInsecure", false)) put("insecure", true)
                    ts.optJSONArray("alpn")?.takeIf { it.length() > 0 }?.let { put("alpn", it) }
                    ts.optString("fingerprint").takeIf { it.isNotBlank() }?.let { fp ->
                        put("utls", JSONObject().apply {
                            put("enabled", true)
                            put("fingerprint", fp)
                        })
                    }
                }
            }
            "reality" -> {
                val rs = stream.optJSONObject("realitySettings") ?: return null
                val pbk = rs.optString("publicKey").ifBlank { rs.optString("public_key") }
                if (pbk.isBlank()) return null
                JSONObject().apply {
                    put("enabled", true)
                    rs.optString("serverName").takeIf { it.isNotBlank() }?.let { put("server_name", it) }
                    put("utls", JSONObject().apply {
                        put("enabled", true)
                        put("fingerprint", rs.optString("fingerprint").ifBlank { "chrome" })
                    })
                    put("reality", JSONObject().apply {
                        put("enabled", true)
                        put("public_key", pbk)
                        put("short_id", rs.optString("shortId").ifBlank { rs.optString("short_id") })
                    })
                }
            }
            else -> null
        }

        val transportObj = when (network) {
            "ws" -> {
                val ws = stream.optJSONObject("wsSettings") ?: JSONObject()
                buildWsTransport(ws.optString("path", "/"), ws.optJSONObject("headers")?.optString("Host").orEmpty())
            }
            "grpc" -> {
                val grpc = stream.optJSONObject("grpcSettings") ?: JSONObject()
                JSONObject().apply {
                    put("type", "grpc")
                    put("service_name", grpc.optString("serviceName"))
                }
            }
            "httpupgrade" -> {
                val hu = stream.optJSONObject("httpupgradeSettings") ?: JSONObject()
                JSONObject().apply {
                    put("type", "httpupgrade")
                    put("path", hu.optString("path", "/").ifBlank { "/" })
                    hu.optString("host").takeIf { it.isNotBlank() }?.let { put("host", it) }
                }
            }
            "http", "h2" -> {
                val h = stream.optJSONObject("httpSettings") ?: JSONObject()
                JSONObject().apply {
                    put("type", "http")
                    put("path", h.optString("path", "/").ifBlank { "/" })
                    h.optJSONArray("host")?.takeIf { it.length() > 0 }?.let { put("host", it) }
                }
            }
            else -> null
        }

        return when (protocol) {
            "vless", "vmess" -> {
                val vnext = settings.optJSONArray("vnext")?.optJSONObject(0) ?: return null
                val user = vnext.optJSONArray("users")?.optJSONObject(0) ?: return null
                val host = vnext.optString("address").takeIf { it.isNotBlank() } ?: return null
                val port = vnext.optInt("port", 443).takeIf { it in 1..65535 } ?: return null
                val uuid = user.optString("id").takeIf { it.isNotBlank() } ?: return null

                JSONObject().apply {
                    put("type", protocol)
                    put("tag", tag)
                    put("server", host)
                    put("server_port", port)
                    put("uuid", uuid)
                    if (protocol == "vless") {
                        put("packet_encoding", "xudp")
                        val rawFlow = user.optString("flow")
                        val cleanFlow = if (rawFlow.startsWith("xtls-rprx-vision")) "xtls-rprx-vision" else rawFlow
                        if (cleanFlow.isNotBlank() && tlsObj != null && transportObj == null) {
                            put("flow", cleanFlow)
                        }
                    } else {
                        put("security", user.optString("security", "auto").ifBlank { "auto" })
                        put("alter_id", user.optInt("alterId", 0))
                        put("packet_encoding", "xudp")
                    }
                    if (tlsObj != null) {
                        if (!tlsObj.has("server_name")) tlsObj.put("server_name", host)
                        put("tls", tlsObj)
                    }
                    if (transportObj != null) put("transport", transportObj)
                }
            }
            "trojan", "shadowsocks" -> {
                val srv = settings.optJSONArray("servers")?.optJSONObject(0) ?: return null
                val host = srv.optString("address").takeIf { it.isNotBlank() } ?: return null
                val port = srv.optInt("port", 443).takeIf { it in 1..65535 } ?: return null
                val password = srv.optString("password").takeIf { it.isNotBlank() } ?: return null
                JSONObject().apply {
                    put("type", protocol)
                    put("tag", tag)
                    put("server", host)
                    put("server_port", port)
                    put("password", password)
                    if (protocol == "shadowsocks") {
                        val method = srv.optString("method").takeIf { it.isNotBlank() } ?: return null
                        put("method", method)
                    } else {
                        val finalTls = tlsObj ?: JSONObject().apply {
                            put("enabled", true)
                            put("server_name", host)
                        }
                        if (!finalTls.has("server_name")) finalTls.put("server_name", host)
                        put("tls", finalTls)
                        if (transportObj != null) put("transport", transportObj)
                    }
                }
            }
            else -> null
        }
    }

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        return rawQuery.split("&").mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) return@mapNotNull null
            val k = safeUrlDecode(pair.substring(0, idx))
            val v = safeUrlDecode(pair.substring(idx + 1))
            k.lowercase() to v
        }.toMap()
    }

    private fun buildWsTransport(rawPath: String, host: String): JSONObject {
        val cleanInput = rawPath.ifBlank { "/" }
        var path = cleanInput
        var earlyData = 0

        if (cleanInput.contains("?ed=")) {
            path = cleanInput.substringBefore("?ed=").ifBlank { "/" }
            val edStr = cleanInput.substringAfter("?ed=").substringBefore("&")
            earlyData = edStr.toIntOrNull() ?: 0
        }

        return JSONObject().apply {
            put("type", "ws")
            put("path", path)
            if (host.isNotBlank()) {
                put("headers", JSONObject().apply { put("Host", host) })
            }
            if (earlyData > 0) {
                put("max_early_data", earlyData)
                put("early_data_header_name", "Sec-WebSocket-Protocol")
            }
        }
    }

    private fun buildTlsAndTransport(
        q: Map<String, String>,
        host: String,
        defaultTls: Boolean
    ): Pair<JSONObject?, JSONObject?>? {
        val netType = q["type"].orEmpty().lowercase()
        if (netType in UNSUPPORTED_TRANSPORTS) return null

        val security = q["security"].orEmpty().lowercase()
        val useTls = security == "tls" || security == "reality" || (security.isBlank() && defaultTls)

        val tlsObj = if (useTls) {
            if (security == "reality" && q["pbk"].orEmpty().isBlank()) {
                return null
            }
            JSONObject().apply {
                put("enabled", true)
                val sni = q["sni"].orEmpty().ifBlank { q["peer"].orEmpty() }.ifBlank { host }
                put("server_name", sni)
                if (q["allowinsecure"] == "1" || q["insecure"] == "1" || q["allow_insecure"] == "1") {
                    put("insecure", true)
                }
                val alpn = q["alpn"].orEmpty()
                if (alpn.isNotBlank()) {
                    val alpnList = alpn.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    if (alpnList.isNotEmpty()) put("alpn", JSONArray(alpnList))
                }
                val fp = q["fp"].orEmpty().ifBlank { if (security == "reality") "chrome" else "" }
                if (fp.isNotBlank()) {
                    put("utls", JSONObject().apply {
                        put("enabled", true)
                        put("fingerprint", fp)
                    })
                }
                if (security == "reality") {
                    put("reality", JSONObject().apply {
                        put("enabled", true)
                        put("public_key", q["pbk"].orEmpty())
                        put("short_id", q["sid"].orEmpty())
                    })
                }
            }
        } else null

        val transportObj = when (netType) {
            "ws" -> buildWsTransport(q["path"].orEmpty(), q["host"].orEmpty())
            "grpc" -> JSONObject().apply {
                put("type", "grpc")
                put("service_name", q["servicename"].orEmpty().ifBlank { q["path"].orEmpty() })
            }
            "httpupgrade" -> JSONObject().apply {
                put("type", "httpupgrade")
                put("path", q["path"].orEmpty().ifBlank { "/" })
                val h = q["host"].orEmpty()
                if (h.isNotBlank()) put("host", h)
            }
            "http", "h2" -> JSONObject().apply {
                put("type", "http")
                put("path", q["path"].orEmpty().ifBlank { "/" })
                val h = q["host"].orEmpty()
                if (h.isNotBlank()) put("host", JSONArray(h.split(",").map { it.trim() }.filter { it.isNotEmpty() }))
            }
            else -> null
        }

        return tlsObj to transportObj
    }

    private fun parseVless(raw: String, tag: String): JSONObject? {
        val uri = parseUriFlexible(raw) ?: return null
        val uuid = uri.userInfo.takeIf { it.isNotBlank() } ?: return null
        val (tls, transport) = buildTlsAndTransport(uri.query, uri.host, defaultTls = false) ?: return null

        return JSONObject().apply {
            put("type", "vless")
            put("tag", tag)
            put("server", uri.host)
            put("server_port", uri.port)
            put("uuid", uuid)
            put("packet_encoding", "xudp")
            val rawFlow = uri.query["flow"].orEmpty()
            val cleanFlow = if (rawFlow.startsWith("xtls-rprx-vision")) "xtls-rprx-vision" else rawFlow
            // sing-box разрешает flow (xtls-rprx-vision) только с включённым TLS и без транспортного слоя
            if (cleanFlow.isNotBlank() && tls != null && transport == null) {
                put("flow", cleanFlow)
            }
            if (tls != null) put("tls", tls)
            if (transport != null) put("transport", transport)
        }
    }

    private fun parseTrojan(raw: String, tag: String): JSONObject? {
        val uri = parseUriFlexible(raw) ?: return null
        val password = uri.userInfo.takeIf { it.isNotBlank() } ?: return null
        val (tls, transport) = buildTlsAndTransport(uri.query, uri.host, defaultTls = true) ?: return null

        return JSONObject().apply {
            put("type", "trojan")
            put("tag", tag)
            put("server", uri.host)
            put("server_port", uri.port)
            put("password", password)
            if (tls != null) put("tls", tls)
            if (transport != null) put("transport", transport)
        }
    }

    private fun parseVmess(raw: String, tag: String): JSONObject? {
        val b64 = raw.substringAfter("://").substringBefore("#").trim()
        val jsonStr = decodeBase64(b64) ?: return null
        val v = JSONObject(jsonStr)
        val host = v.optString("add").takeIf { it.isNotBlank() } ?: return null
        val port = v.optInt("port", 443).takeIf { it in 1..65535 } ?: return null
        val uuid = v.optString("id").takeIf { it.isNotBlank() } ?: return null
        val net = v.optString("net", "tcp").lowercase()
        if (net in UNSUPPORTED_TRANSPORTS) return null

        return JSONObject().apply {
            put("type", "vmess")
            put("tag", tag)
            put("server", host)
            put("server_port", port)
            put("uuid", uuid)
            put("security", v.optString("scy", "auto").ifBlank { "auto" })
            put("alter_id", v.optInt("aid", 0))
            put("packet_encoding", "xudp")

            if (v.optString("tls").equals("tls", ignoreCase = true)) {
                put("tls", JSONObject().apply {
                    put("enabled", true)
                    put("server_name", v.optString("sni").ifBlank { v.optString("host") }.ifBlank { host })
                    if (v.optString("allowInsecure") == "1" || v.optBoolean("allowInsecure", false)) {
                        put("insecure", true)
                    }
                    val alpn = v.optString("alpn")
                    if (alpn.isNotBlank()) {
                        put("alpn", JSONArray(alpn.split(",").map { it.trim() }.filter { it.isNotEmpty() }))
                    }
                    val fp = v.optString("fp")
                    if (fp.isNotBlank()) {
                        put("utls", JSONObject().apply {
                            put("enabled", true)
                            put("fingerprint", fp)
                        })
                    }
                })
            }

            when (net) {
                "ws" -> put("transport", buildWsTransport(v.optString("path", "/"), v.optString("host")))
                "grpc" -> put("transport", JSONObject().apply {
                    put("type", "grpc")
                    put("service_name", v.optString("path"))
                })
                "httpupgrade" -> put("transport", JSONObject().apply {
                    put("type", "httpupgrade")
                    put("path", v.optString("path", "/").ifBlank { "/" })
                    val h = v.optString("host")
                    if (h.isNotBlank()) put("host", h)
                })
                "h2", "http" -> put("transport", JSONObject().apply {
                    put("type", "http")
                    put("path", v.optString("path", "/").ifBlank { "/" })
                    val h = v.optString("host")
                    if (h.isNotBlank()) put("host", JSONArray(h.split(",").map { it.trim() }.filter { it.isNotEmpty() }))
                })
            }
        }
    }

    private fun parseShadowsocks(raw: String, tag: String): JSONObject? {
        val body = raw.substringAfter("://").substringBefore("#").substringBefore("?")
        val (methodPass, hostPort) = if (body.contains("@")) {
            val left = safeUrlDecode(body.substringBefore("@"))
            val decodedLeft = if (left.contains(":")) left else (decodeBase64(left) ?: left)
            decodedLeft to body.substringAfter("@")
        } else {
            val decoded = decodeBase64(body) ?: return null
            if (!decoded.contains("@")) return null
            decoded.substringBefore("@") to decoded.substringAfter("@")
        }
        val method = methodPass.substringBefore(":").trim()
        val password = methodPass.substringAfter(":", "")
        val host: String
        val port: Int
        if (hostPort.startsWith("[")) {
            host = hostPort.substringAfter("[").substringBefore("]")
            port = hostPort.substringAfter("]:", "443").toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        } else {
            host = hostPort.substringBeforeLast(":").trim()
            port = hostPort.substringAfterLast(":").toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        }
        if (host.isBlank() || method.isBlank() || password.isBlank()) return null

        return JSONObject().apply {
            put("type", "shadowsocks")
            put("tag", tag)
            put("server", host)
            put("server_port", port)
            put("method", method)
            put("password", password)
        }
    }

    private fun parseHysteria2(raw: String, tag: String): JSONObject? {
        val uri = parseUriFlexible(raw) ?: return null
        val password = uri.userInfo.takeIf { it.isNotBlank() } ?: return null
        val q = uri.query

        return JSONObject().apply {
            put("type", "hysteria2")
            put("tag", tag)
            put("server", uri.host)
            put("server_port", uri.port)
            put("password", password)
            put("tls", JSONObject().apply {
                put("enabled", true)
                put("server_name", q["sni"].orEmpty().ifBlank { uri.host })
                if (q["insecure"] == "1" || q["allowinsecure"] == "1" || q["allow_insecure"] == "1") {
                    put("insecure", true)
                }
                val alpn = q["alpn"].orEmpty()
                if (alpn.isNotBlank()) {
                    put("alpn", JSONArray(alpn.split(",").map { it.trim() }.filter { it.isNotEmpty() }))
                }
            })
            val obfs = q["obfs"].orEmpty().lowercase()
            val obfsPass = q["obfs-password"].orEmpty()
            if (obfs == "salamander" && obfsPass.isNotBlank()) {
                put("obfs", JSONObject().apply {
                    put("type", "salamander")
                    put("password", obfsPass)
                })
            }
        }
    }

    private fun parseTuic(raw: String, tag: String): JSONObject? {
        val uri = parseUriFlexible(raw) ?: return null
        val parts = uri.userInfo.split(":", limit = 2)
        val uuid = parts.getOrNull(0)?.takeIf { it.isNotBlank() } ?: return null
        val password = parts.getOrNull(1).orEmpty()
        val q = uri.query

        return JSONObject().apply {
            put("type", "tuic")
            put("tag", tag)
            put("server", uri.host)
            put("server_port", uri.port)
            put("uuid", uuid)
            if (password.isNotBlank()) put("password", password)
            put("congestion_control", q["congestion_control"].orEmpty().ifBlank { "bbr" })
            put("udp_relay_mode", q["udp_relay_mode"].orEmpty().ifBlank { "native" })
            put("tls", JSONObject().apply {
                put("enabled", true)
                val disableSni = q["disable_sni"] == "1" || q["disable_sni"].equals("true", true)
                put("disable_sni", disableSni)
                if (!disableSni) {
                    put("server_name", q["sni"].orEmpty().ifBlank { uri.host })
                }
                if (q["allow_insecure"] == "1" || q["allowinsecure"] == "1" || q["insecure"] == "1") {
                    put("insecure", true)
                }
                val alpn = q["alpn"].orEmpty().ifBlank { "h3" }
                put("alpn", JSONArray(alpn.split(",").map { it.trim() }.filter { it.isNotEmpty() }))
            })
        }
    }

    private fun decodeBase64(input: String): String? {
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
