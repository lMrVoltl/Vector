package com.voltage.vector.data

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder

object SingBoxConfigBuilder {

    fun buildConfigJson(
        settings: AppSettings,
        nodes: List<ServerNode>
    ): String {
        val outbounds = JSONArray()
        val nodeTags = mutableListOf<String>()
        var selectedTag: String? = null

        nodes.forEachIndexed { idx, node ->
            val tag = "node_$idx"
            val outboundObj = convertNodeToOutbound(node, tag)
            if (outboundObj != null) {
                outbounds.put(outboundObj)
                nodeTags.add(tag)
                if (node.id == settings.selectedNodeId) {
                    selectedTag = tag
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

        val dnsRaw = settings.dnsServer.ifBlank { "1.1.1.1" }
        val remoteDnsAddress = if (dnsRaw.contains("://")) dnsRaw else "tcp://$dnsRaw"

        val dnsObj = JSONObject().apply {
            put("servers", JSONArray().apply {
                put(JSONObject().apply {
                    put("tag", "dns_remote")
                    put("address", remoteDnsAddress)
                    put("detour", finalOutbound)
                })
                put(JSONObject().apply {
                    put("tag", "dns_direct")
                    put("address", "77.88.8.8")
                    put("detour", "direct")
                })
            })
            put("rules", JSONArray().apply {
                // Разрываем DNS-петлю: домены самих VPN-серверов резолвим напрямую
                put(JSONObject().apply {
                    put("outbound", "any")
                    put("server", "dns_direct")
                })
                if ("ru_direct" in settings.autoRuleSets) {
                    put(JSONObject().apply {
                        put("domain_suffix", JSONArray(listOf(".ru", ".xn--p1ai", ".su")))
                        put("server", "dns_direct")
                    })
                }
            })
            put("final", "dns_remote")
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
            if (settings.bypassLan) {
                put(JSONObject().apply {
                    put("ip_is_private", true)
                    put("outbound", "direct")
                })
            }

            if ("ru_direct" in settings.autoRuleSets) {
                put(JSONObject().apply {
                    put("domain_suffix", JSONArray(listOf(".ru", ".xn--p1ai", ".su")))
                    put("outbound", "direct")
                })
            }
            if ("banks_direct" in settings.autoRuleSets) {
                put(JSONObject().apply {
                    put("domain_suffix", JSONArray(listOf(
                        "sberbank.ru", "online.sberbank.ru", "tbank.ru", "tinkoff.ru",
                        "alfabank.ru", "vtb.ru", "gosuslugi.ru", "nalog.gov.ru", "ozon.ru", "wildberries.ru"
                    )))
                    put("outbound", "direct")
                })
            }
            if ("youtube_byedpi" in settings.autoRuleSets && settings.routingMode == RoutingMode.HYBRID) {
                put(JSONObject().apply {
                    put("domain_suffix", JSONArray(listOf(
                        "youtube.com", "youtu.be", "googlevideo.com", "ytimg.com",
                        "ggpht.com", "discord.com", "discord.gg", "discordapp.com"
                    )))
                    put("outbound", "byedpi")
                })
            }

            val grouped = settings.domainRules.groupBy { it.action }
            grouped.forEach { (action, list) ->
                val targetOut = when (action) {
                    DomainRuleAction.PROXY -> if (hasNodes) "proxy" else "direct"
                    DomainRuleAction.DIRECT -> "direct"
                    DomainRuleAction.BYEDPI -> if (settings.routingMode != RoutingMode.AUTO) "byedpi" else "direct"
                    DomainRuleAction.BLOCK -> "block"
                }
                put(JSONObject().apply {
                    put("domain_suffix", JSONArray(list.map { it.domain }))
                    put("outbound", targetOut)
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

        return root.toString(2)
    }

    private fun convertNodeToOutbound(node: ServerNode, tag: String): JSONObject? {
        val raw = node.rawUri.trim()
        return try {
            when {
                raw.startsWith("{") -> JSONObject(raw).apply { put("tag", tag) }
                raw.startsWith("vless://", true) -> parseVless(raw, tag)
                raw.startsWith("trojan://", true) -> parseTrojan(raw, tag)
                raw.startsWith("vmess://", true) -> parseVmess(raw, tag)
                raw.startsWith("ss://", true) -> parseShadowsocks(raw, tag)
                raw.startsWith("hy2://", true) || raw.startsWith("hysteria2://", true) -> parseHysteria2(raw, tag)
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        return rawQuery.split("&").mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) return@mapNotNull null
            val k = runCatching { URLDecoder.decode(pair.substring(0, idx), "UTF-8") }.getOrDefault(pair.substring(0, idx))
            val v = runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrDefault(pair.substring(idx + 1))
            k.lowercase() to v
        }.toMap()
    }

    private fun buildTlsAndTransport(
        q: Map<String, String>,
        host: String,
        defaultTls: Boolean
    ): Pair<JSONObject?, JSONObject?> {
        val security = q["security"].orEmpty().lowercase()
        val useTls = security == "tls" || security == "reality" || (security.isBlank() && defaultTls)

        val tlsObj = if (useTls) {
            JSONObject().apply {
                put("enabled", true)
                val sni = q["sni"].orEmpty().ifBlank { q["peer"].orEmpty() }.ifBlank { host }
                put("server_name", sni)
                if (q["allowinsecure"] == "1" || q["insecure"] == "1") {
                    put("insecure", true)
                }
                val alpn = q["alpn"].orEmpty()
                if (alpn.isNotBlank()) {
                    put("alpn", JSONArray(alpn.split(",").map { it.trim() }.filter { it.isNotEmpty() }))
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

        val netType = q["type"].orEmpty().lowercase()
        val transportObj = when (netType) {
            "ws" -> JSONObject().apply {
                put("type", "ws")
                put("path", q["path"].orEmpty().ifBlank { "/" })
                val wsHost = q["host"].orEmpty()
                if (wsHost.isNotBlank()) {
                    put("headers", JSONObject().apply { put("Host", wsHost) })
                }
            }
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
            else -> null
        }

        return tlsObj to transportObj
    }

    private fun parseVless(raw: String, tag: String): JSONObject? {
        val uri = URI(raw)
        val uuid = uri.userInfo ?: return null
        val host = uri.host ?: return null
        val port = if (uri.port > 0) uri.port else 443
        val q = parseQuery(uri.rawQuery)
        val (tls, transport) = buildTlsAndTransport(q, host, defaultTls = false)

        return JSONObject().apply {
            put("type", "vless")
            put("tag", tag)
            put("server", host)
            put("server_port", port)
            put("uuid", uuid)
            put("packet_encoding", "xudp")
            val rawFlow = q["flow"].orEmpty()
            val cleanFlow = if (rawFlow.startsWith("xtls-rprx-vision")) "xtls-rprx-vision" else rawFlow
            if (cleanFlow.isNotBlank()) put("flow", cleanFlow)
            if (tls != null) put("tls", tls)
            if (transport != null) put("transport", transport)
        }
    }

    private fun parseTrojan(raw: String, tag: String): JSONObject? {
        val uri = URI(raw)
        val password = uri.userInfo ?: return null
        val host = uri.host ?: return null
        val port = if (uri.port > 0) uri.port else 443
        val q = parseQuery(uri.rawQuery)
        val (tls, transport) = buildTlsAndTransport(q, host, defaultTls = true)

        return JSONObject().apply {
            put("type", "trojan")
            put("tag", tag)
            put("server", host)
            put("server_port", port)
            put("password", password)
            if (tls != null) put("tls", tls)
            if (transport != null) put("transport", transport)
        }
    }

    private fun parseVmess(raw: String, tag: String): JSONObject? {
        val b64 = raw.substringAfter("://").trim()
        val jsonStr = decodeBase64(b64) ?: return null
        val v = JSONObject(jsonStr)
        val host = v.optString("add").takeIf { it.isNotBlank() } ?: return null
        val port = v.optInt("port", 443)
        val uuid = v.optString("id").takeIf { it.isNotBlank() } ?: return null

        return JSONObject().apply {
            put("type", "vmess")
            put("tag", tag)
            put("server", host)
            put("server_port", port)
            put("uuid", uuid)
            put("security", v.optString("scy", "auto").ifBlank { "auto" })
            put("alter_id", v.optInt("aid", 0))

            if (v.optString("tls").equals("tls", ignoreCase = true)) {
                put("tls", JSONObject().apply {
                    put("enabled", true)
                    put("server_name", v.optString("sni").ifBlank { v.optString("host") }.ifBlank { host })
                })
            }
            if (v.optString("net").equals("ws", ignoreCase = true)) {
                put("transport", JSONObject().apply {
                    put("type", "ws")
                    put("path", v.optString("path", "/").ifBlank { "/" })
                    val wsHost = v.optString("host")
                    if (wsHost.isNotBlank()) put("headers", JSONObject().apply { put("Host", wsHost) })
                })
            }
        }
    }

    private fun parseShadowsocks(raw: String, tag: String): JSONObject? {
        val body = raw.substringAfter("://").substringBefore("#").substringBefore("?")
        val (methodPass, hostPort) = if (body.contains("@")) {
            val left = body.substringBefore("@")
            val decodedLeft = if (left.contains(":")) left else (decodeBase64(left) ?: left)
            decodedLeft to body.substringAfter("@")
        } else {
            val decoded = decodeBase64(body) ?: return null
            decoded.substringBefore("@") to decoded.substringAfter("@")
        }
        val method = methodPass.substringBefore(":")
        val password = methodPass.substringAfter(":")
        val host = hostPort.substringBeforeLast(":").trim('[', ']')
        val port = hostPort.substringAfterLast(":").toIntOrNull() ?: 443
        if (host.isBlank() || method.isBlank()) return null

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
        val uri = URI(raw)
        val password = uri.userInfo ?: return null
        val host = uri.host ?: return null
        val port = if (uri.port > 0) uri.port else 443
        val q = parseQuery(uri.rawQuery)

        return JSONObject().apply {
            put("type", "hysteria2")
            put("tag", tag)
            put("server", host)
            put("server_port", port)
            put("password", password)
            put("tls", JSONObject().apply {
                put("enabled", true)
                put("server_name", q["sni"].orEmpty().ifBlank { host })
                if (q["insecure"] == "1") put("insecure", true)
            })
            val obfs = q["obfs"].orEmpty()
            if (obfs.isNotBlank()) {
                put("obfs", JSONObject().apply {
                    put("type", obfs)
                    put("password", q["obfs-password"].orEmpty())
                })
            }
        }
    }

    private fun decodeBase64(input: String): String? {
        val cleaned = input.replace(Regex("\\s+"), "")
        val padded = when (cleaned.length % 4) {
            2 -> "$cleaned=="
            3 -> "$cleaned="
            else -> cleaned
        }
        return runCatching { String(Base64.decode(padded, Base64.DEFAULT), Charsets.UTF_8) }.getOrNull()
            ?: runCatching { String(Base64.decode(padded, Base64.URL_SAFE or Base64.NO_WRAP), Charsets.UTF_8) }.getOrNull()
    }
}
