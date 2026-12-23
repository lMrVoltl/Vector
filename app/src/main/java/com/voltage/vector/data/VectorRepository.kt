package com.voltage.vector.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class VectorRepository(private val context: Context) {

    private val dataFile: File get() = File(context.filesDir, "vector_subscriptions.json")
    private val settingsFile: File get() = File(context.filesDir, "vector_settings.json")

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
        if (!settingsFile.exists()) return AppSettings()
        return try {
            val o = JSONObject(settingsFile.readText())
            AppSettings(
                dynamicColor = o.optBoolean("dynamicColor", true),
                themeMode = ThemeMode.entries.firstOrNull { it.key == o.optString("themeMode") }
                    ?: ThemeMode.SYSTEM,
                hapticsEnabled = o.optBoolean("hapticsEnabled", true),
                routingMode = RoutingMode.entries.firstOrNull { it.key == o.optString("routingMode") }
                    ?: RoutingMode.AUTO,
                pingIntervalSec = o.optInt("pingIntervalSec", 180),
                pingToleranceMs = o.optInt("pingToleranceMs", 80),
                testUrl = o.optString("testUrl", "https://www.gstatic.com/generate_204"),
                mtu = o.optInt("mtu", 1500),
                tunStack = o.optString("tunStack", "mixed"),
                enableIpv6 = o.optBoolean("enableIpv6", false),
                bypassLan = o.optBoolean("bypassLan", true),
                dnsServer = o.optString("dnsServer", "1.1.1.1"),
                byeDpiArgs = o.optString("byeDpiArgs", "--split 1 --disorder 1 --auto=torst"),
                selectedNodeId = o.optString("selectedNodeId", "AUTO_BEST")
            )
        } catch (_: Exception) {
            AppSettings()
        }
    }

    fun saveSettings(settings: AppSettings) {
        val o = JSONObject().apply {
            put("dynamicColor", settings.dynamicColor)
            put("themeMode", settings.themeMode.key)
            put("hapticsEnabled", settings.hapticsEnabled)
            put("routingMode", settings.routingMode.key)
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
        }
        settingsFile.writeText(o.toString())
    }
}
