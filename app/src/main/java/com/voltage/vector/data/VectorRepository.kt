package com.voltage.vector.data

import android.content.Context
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.UUID

class VectorRepository(private val context: Context) {

    private val dataFile: File get() = File(context.filesDir, "vector_subscriptions.json")
    private val settingsFile: File get() = File(context.filesDir, "vector_settings.json")

    private fun generateDeviceHwid(): String {
        val raw = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty().ifBlank { UUID.randomUUID().toString() }
        val bytes = MessageDigest.getInstance("SHA-256").digest("volt-vector-$raw".toByteArray())
        return bytes.take(16).joinToString("") { "%02x".format(it) }
    }

    fun loadSubscriptionsAndNodes(): Pair<List<SubscriptionItem>, List<ServerNode>> {
        if (!dataFile.exists()) return emptyList<SubscriptionItem>() to emptyList()
        return try {
            val root = JSONObject(dataFile.readText())
            val subsArr = root.optJSONArray("subscriptions") ?: JSONArray()
            val nodesArr = root.optJSONArray("nodes") ?: JSONArray()

            val subs = List(subsArr.length()) { i ->
                val o = subsArr.getJSONObject(i)
                SubscriptionItem(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    url = o.getString("url"),
                    updatedAt = o.optLong("updatedAt", System.currentTimeMillis()),
                    enabledInPool = o.optBoolean("enabledInPool", true),
                    usedBytes = o.optLong("usedBytes", -1L),
                    totalBytes = o.optLong("totalBytes", -1L)
                )
            }

            val nodes = List(nodesArr.length()) { i ->
                val o = nodesArr.getJSONObject(i)
                ServerNode(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    protocol = o.getString("protocol"),
                    host = o.getString("host"),
                    port = o.getInt("port"),
                    rawUri = o.getString("rawUri"),
                    subscriptionId = o.getString("subscriptionId"),
                    subscriptionName = o.getString("subscriptionName"),
                    pingMs = o.optInt("pingMs", -1),
                    enabledInPool = o.optBoolean("enabledInPool", true)
                )
            }
            subs to nodes
        } catch (_: Exception) {
            emptyList<SubscriptionItem>() to emptyList()
        }
    }

    fun saveSubscriptionsAndNodes(subs: List<SubscriptionItem>, nodes: List<ServerNode>) {
        val subsArr = JSONArray()
        subs.forEach { s ->
            subsArr.put(JSONObject().apply {
                put("id", s.id)
                put("name", s.name)
                put("url", s.url)
                put("updatedAt", s.updatedAt)
                put("enabledInPool", s.enabledInPool)
                put("usedBytes", s.usedBytes)
                put("totalBytes", s.totalBytes)
            })
        }

        val nodesArr = JSONArray()
        nodes.forEach { n ->
            nodesArr.put(JSONObject().apply {
                put("id", n.id)
                put("name", n.name)
                put("protocol", n.protocol)
                put("host", n.host)
                put("port", n.port)
                put("rawUri", n.rawUri)
                put("subscriptionId", n.subscriptionId)
                put("subscriptionName", n.subscriptionName)
                put("pingMs", n.pingMs)
                put("enabledInPool", n.enabledInPool)
            })
        }

        val root = JSONObject().apply {
            put("subscriptions", subsArr)
            put("nodes", nodesArr)
        }
        dataFile.writeText(root.toString())
    }

    fun loadSettings(): AppSettings {
        if (!settingsFile.exists()) {
            val initial = AppSettings(hwid = generateDeviceHwid())
            saveSettings(initial)
            return initial
        }
        return try {
            val o = JSONObject(settingsFile.readText())
            val savedHwid = o.optString("hwid", "").ifBlank { generateDeviceHwid() }

            val appsArr = o.optJSONArray("selectedAppPackages") ?: JSONArray()
            val selectedApps = buildSet {
                for (i in 0 until appsArr.length()) add(appsArr.getString(i))
            }

            val autoArr = o.optJSONArray("autoRuleSets")
            val autoRules = if (autoArr != null) {
                buildSet { for (i in 0 until autoArr.length()) add(autoArr.getString(i)) }
            } else {
                setOf("ru_direct", "youtube_byedpi")
            }

            val domArr = o.optJSONArray("domainRules") ?: JSONArray()
            val domainRules = List(domArr.length()) { i ->
                val d = domArr.getJSONObject(i)
                DomainRule(
                    id = d.optString("id", UUID.randomUUID().toString()),
                    domain = d.getString("domain"),
                    action = DomainRuleAction.entries.firstOrNull { it.key == d.optString("action") }
                        ?: DomainRuleAction.PROXY
                )
            }

            val svcArr = o.optJSONArray("customServices") ?: JSONArray()
            val customServices = buildList {
                for (i in 0 until svcArr.length()) {
                    val s = svcArr.optJSONObject(i) ?: continue
                    val name = s.optString("name").trim()
                    val url = s.optString("url").trim()
                    if (name.isNotBlank() && url.isNotBlank()) {
                        add(
                            ServiceCheckItem(
                                id = s.optString("id", UUID.randomUUID().toString()),
                                name = name,
                                url = url,
                                isCustom = true
                            )
                        )
                    }
                }
            }

            AppSettings(
                dynamicColor = o.optBoolean("dynamicColor", true),
                themeMode = ThemeMode.entries.firstOrNull { it.key == o.optString("themeMode") }
                    ?: ThemeMode.SYSTEM,
                hapticsEnabled = o.optBoolean("hapticsEnabled", true),
                routingMode = RoutingMode.entries.firstOrNull { it.key == o.optString("routingMode") }
                    ?: RoutingMode.AUTO,
                serverViewMode = ServerViewMode.entries.firstOrNull { it.key == o.optString("serverViewMode") }
                    ?: ServerViewMode.ARC,
                sendHwid = o.optBoolean("sendHwid", true),
                hwid = savedHwid,
                pingIntervalSec = o.optInt("pingIntervalSec", 180),
                pingToleranceMs = o.optInt("pingToleranceMs", 80),
                testUrl = o.optString("testUrl", "https://www.gstatic.com/generate_204"),
                mtu = o.optInt("mtu", 1500),
                tunStack = o.optString("tunStack", "mixed"),
                enableIpv6 = o.optBoolean("enableIpv6", false),
                bypassLan = o.optBoolean("bypassLan", true),
                dnsServer = o.optString("dnsServer", "1.1.1.1"),
                byeDpiArgs = o.optString("byeDpiArgs", "--disorder 1 --split 1+s --tlsrec 1+s").let { saved ->
                    if (saved.isBlank() ||
                        saved == "--split 1 --disorder 1 --auto=torst" ||
                        saved == "--oob 1 --tlsrec 1+s --auto=torst"
                    ) {
                        "--disorder 1 --split 1+s --tlsrec 1+s"
                    } else {
                        saved
                    }
                },
                selectedNodeId = o.optString("selectedNodeId", "AUTO_BEST"),
                splitAppMode = SplitAppMode.entries.firstOrNull { it.key == o.optString("splitAppMode") }
                    ?: SplitAppMode.BYPASS,
                selectedAppPackages = selectedApps,
                domainRules = domainRules,
                autoRuleSets = autoRules,
                customServices = customServices
            )
        } catch (_: Exception) {
            AppSettings(hwid = generateDeviceHwid())
        }
    }

    fun saveSettings(settings: AppSettings) {
        val appsArr = JSONArray().apply { settings.selectedAppPackages.forEach { put(it) } }
        val autoArr = JSONArray().apply { settings.autoRuleSets.forEach { put(it) } }
        val domArr = JSONArray().apply {
            settings.domainRules.forEach { r ->
                put(JSONObject().apply {
                    put("id", r.id)
                    put("domain", r.domain)
                    put("action", r.action.key)
                })
            }
        }
        val svcArr = JSONArray().apply {
            settings.customServices.forEach { s ->
                put(JSONObject().apply {
                    put("id", s.id)
                    put("name", s.name)
                    put("url", s.url)
                })
            }
        }

        val o = JSONObject().apply {
            put("dynamicColor", settings.dynamicColor)
            put("themeMode", settings.themeMode.key)
            put("hapticsEnabled", settings.hapticsEnabled)
            put("routingMode", settings.routingMode.key)
            put("serverViewMode", settings.serverViewMode.key)
            put("sendHwid", settings.sendHwid)
            put("hwid", settings.hwid)
            put("pingIntervalSec", settings.pingIntervalSec)
            put("pingToleranceMs", settings.pingToleranceMs)
            put("testUrl", settings.testUrl)
            put("mtu", settings.mtu)
            put("tunStack", settings.tunStack)
            put("enableIpv6", settings.enableIpv6)
            put("bypassLan", settings.bypassLan)
            put("dnsServer", settings.dnsServer)
            put("byeDpiArgs", settings.byeDpiArgs)
            put("selectedNodeId", settings.selectedNodeId)
            put("splitAppMode", settings.splitAppMode.key)
            put("selectedAppPackages", appsArr)
            put("domainRules", domArr)
            put("autoRuleSets", autoArr)
            put("customServices", svcArr)
        }
        settingsFile.writeText(o.toString())
    }
}
