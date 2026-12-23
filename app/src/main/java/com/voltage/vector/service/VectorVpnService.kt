package com.voltage.vector.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import com.voltage.vector.MainActivity
import com.voltage.vector.R
import org.json.JSONObject
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class VectorVpnService : VpnService() {

    companion object {
        const val ACTION_START = "com.voltage.vector.action.START"
        const val ACTION_STOP = "com.voltage.vector.action.STOP"
        const val ACTION_STATE_CHANGED = "com.voltage.vector.action.STATE_CHANGED"
        const val ACTION_LOG = "com.voltage.vector.action.LOG"

        const val EXTRA_IS_RUNNING = "extra_is_running"
        const val EXTRA_MODE = "extra_mode"
        const val EXTRA_NODE_NAME = "extra_node_name"
        const val EXTRA_BYEDPI_ARGS = "extra_byedpi_args"
        const val EXTRA_DNS = "extra_dns"
        const val EXTRA_MTU = "extra_mtu"
        const val EXTRA_SPLIT_MODE = "extra_split_mode"
        const val EXTRA_SPLIT_APPS = "extra_split_apps"
        const val EXTRA_SINGBOX_CONFIG = "extra_singbox_config"

        const val EXTRA_LOG_LEVEL = "extra_log_level"
        const val EXTRA_LOG_TAG = "extra_log_tag"
        const val EXTRA_LOG_MSG = "extra_log_msg"

        private const val CHANNEL_ID = "volt_vector_vpn_channel"
        private const val NOTIFICATION_ID = 1001
    }

    private val vpnExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var tunInterface: ParcelFileDescriptor? = null
    @Volatile private var byeDpiProcess: Process? = null
    @Volatile private var singBoxProcess: Process? = null
    @Volatile private var lastSingBoxOutput: String = ""
    @Volatile private var isRunning = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val mode = intent.getStringExtra(EXTRA_MODE) ?: "auto"
                val nodeName = intent.getStringExtra(EXTRA_NODE_NAME) ?: "Авто-пул"
                val byeDpiArgs = intent.getStringExtra(EXTRA_BYEDPI_ARGS)
                    ?: "--split 1 --disorder 1 --auto=torst"
                val dns = intent.getStringExtra(EXTRA_DNS) ?: "1.1.1.1"
                val mtu = intent.getIntExtra(EXTRA_MTU, 1500)
                val splitMode = intent.getStringExtra(EXTRA_SPLIT_MODE) ?: "bypass"
                val splitApps = intent.getStringArrayListExtra(EXTRA_SPLIT_APPS) ?: arrayListOf()
                val singBoxConfig = intent.getStringExtra(EXTRA_SINGBOX_CONFIG)

                createNotificationChannel()
                val notification = buildNotification("$nodeName • $mode")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }

                vpnExecutor.execute {
                    startTunnel(mode, byeDpiArgs, dns, mtu, splitMode, splitApps, singBoxConfig)
                }
            }
            ACTION_STOP -> {
                vpnExecutor.execute {
                    stopTunnelInternal(stopService = true)
                }
            }
        }
        return START_STICKY
    }

    private fun startTunnel(
        mode: String,
        byeDpiArgs: String,
        dns: String,
        mtu: Int,
        splitMode: String,
        splitApps: List<String>,
        singBoxConfig: String?
    ) {
        if (isRunning) stopTunnelInternal(stopService = false)

        if (mode == "byedpi" || mode == "hybrid") {
            startByeDpi(byeDpiArgs)
        }

        val socksPort = if (mode == "byedpi") {
            if (!waitForLocalPort(1080, byeDpiProcess)) {
                emitLog("ERROR", "ByeDPI", "Порт 1080 не открылся")
                stopTunnelInternal(stopService = true)
                return
            }
            1080
        } else {
            val port = launchSingBoxWithRetry(singBoxConfig)
            if (port <= 0) {
                val detail = lastSingBoxOutput.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
                emitLog("ERROR", "sing-box", "Ядро не смогло открыть локальный SOCKS-порт$detail")
                stopTunnelInternal(stopService = true)
                return
            }
            port
        }

        val builder = Builder()
            .setSession("Volt Vector")
            .setMtu(mtu)
            .addAddress("10.10.0.2", 30)
            .addRoute("0.0.0.0", 0)
            .addDnsServer(dns)

        when (splitMode) {
            "only" -> {
                if (splitApps.isNotEmpty()) {
                    splitApps.forEach { pkg ->
                        if (pkg != packageName) runCatching { builder.addAllowedApplication(pkg) }
                    }
                } else {
                    runCatching { builder.addDisallowedApplication(packageName) }
                }
            }
            "bypass" -> {
                runCatching { builder.addDisallowedApplication(packageName) }
                splitApps.forEach { pkg ->
                    runCatching { builder.addDisallowedApplication(pkg) }
                }
            }
            else -> {
                runCatching { builder.addDisallowedApplication(packageName) }
            }
        }

        val pfd = builder.establish()
        if (pfd == null) {
            emitLog("ERROR", "TUN", "Android не выдал TUN-интерфейс")
            stopTunnelInternal(stopService = true)
            return
        }
        tunInterface = pfd

        try {
            val tproxyConf = File(filesDir, "tproxy.conf")
            tproxyConf.writeText(
                """
                tunnel:
                  mtu: $mtu
                  ipv4: 10.10.0.2
                socks5:
                  port: $socksPort
                  address: 127.0.0.1
                  udp: 'udp'
                misc:
                  task-stack-size: 81920
                """.trimIndent()
            )
            TProxyService.TProxyStartService(tproxyConf.absolutePath, pfd.fd)
            isRunning = true
            emitLog("INFO", "Tunnel", "Мост TUN → 127.0.0.1:$socksPort активен (MTU $mtu)")
            notifyState(true)
        } catch (e: Throwable) {
            emitLog("ERROR", "TProxy", "Ошибка запуска туннеля: ${e.message}")
            stopTunnelInternal(stopService = true)
        }
    }

    private fun pickFreePort(preferred: Int): Int {
        if (preferred > 0) {
            val ok = runCatching {
                ServerSocket(preferred, 1, InetAddress.getByName("127.0.0.1")).use { true }
            }.getOrDefault(false)
            if (ok) return preferred
        }
        return runCatching {
            ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        }.getOrDefault(10808)
    }

    private fun launchSingBoxWithRetry(configJson: String?): Int {
        val candidates = listOf(pickFreePort(10808), pickFreePort(0))
        for (port in candidates) {
            if (startSingBox(configJson, port) && waitForLocalPort(port, singBoxProcess)) {
                return port
            }
            killProcessCleanly(singBoxProcess)
            singBoxProcess = null
        }
        return -1
    }

    private fun waitForLocalPort(port: Int, proc: Process?): Boolean {
        val deadline = System.currentTimeMillis() + 3000L
        while (System.currentTimeMillis() < deadline) {
            if (proc != null && !proc.isAlive) return false
            val ready = runCatching {
                Socket().use { it.connect(InetSocketAddress("127.0.0.1", port), 200) }
                true
            }.getOrDefault(false)
            if (ready) return true
            runCatching { Thread.sleep(80) }
        }
        return false
    }

    private fun killProcessCleanly(proc: Process?) {
        if (proc == null) return
        runCatching {
            proc.destroy()
            if (!proc.waitFor(300, TimeUnit.MILLISECONDS)) {
                proc.destroyForcibly()
                proc.waitFor(200, TimeUnit.MILLISECONDS)
            }
        }
    }

    private fun startSingBox(configJson: String?, port: Int): Boolean {
        val binary = File(applicationInfo.nativeLibraryDir, "libsingbox.so")
        if (!binary.exists()) {
            emitLog("ERROR", "sing-box", "Бинарник libsingbox.so не найден в APK")
            return false
        }
        val configFile = File(filesDir, "singbox_config.json")
        if (!configJson.isNullOrBlank()) {
            val patched = runCatching {
                val root = JSONObject(configJson)
                val inbounds = root.optJSONArray("inbounds")
                if (inbounds != null && inbounds.length() > 0) {
                    inbounds.getJSONObject(0).put("listen_port", port)
                }
                root.toString(2)
            }.getOrDefault(configJson)
            configFile.writeText(patched)
        }
        if (!configFile.exists()) {
            emitLog("ERROR", "sing-box", "Конфиг sing-box отсутствует")
            return false
        }

        return try {
            lastSingBoxOutput = ""
            killProcessCleanly(singBoxProcess)
            val proc = ProcessBuilder(
                binary.absolutePath,
                "run",
                "-c", configFile.absolutePath,
                "-D", filesDir.absolutePath
            ).redirectErrorStream(true).start()
            singBoxProcess = proc

            thread(isDaemon = true) {
                runCatching {
                    proc.inputStream.bufferedReader().forEachLine { line ->
                        val trimmed = line.replace(Regex("\u001B\\[[0-9;]*m"), "").trim()
                        if (trimmed.isNotEmpty()) {
                            lastSingBoxOutput = trimmed.take(180)
                            val level = when {
                                trimmed.contains("ERROR", true) || trimmed.contains("FATAL", true) -> "ERROR"
                                trimmed.contains("WARN", true) -> "WARN"
                                else -> "INFO"
                            }
                            emitLog(level, "sing-box", trimmed.take(220))
                        }
                    }
                }
            }
            emitLog("INFO", "sing-box", "Запуск ядра на порту $port...")
            true
        } catch (e: Exception) {
            emitLog("ERROR", "sing-box", "Сбой запуска: ${e.message}")
            false
        }
    }

    private fun startByeDpi(rawArgs: String) {
        val binary = File(applicationInfo.nativeLibraryDir, "libciadpi.so")
        if (!binary.exists()) {
            emitLog("WARN", "ByeDPI", "libciadpi.so не найден")
            return
        }
        try {
            killProcessCleanly(byeDpiProcess)
            val extraArgs = rawArgs.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            val cmd = mutableListOf(
                binary.absolutePath,
                "--ip", "127.0.0.1",
                "--port", "1080"
            )
            cmd.addAll(extraArgs)
            byeDpiProcess = ProcessBuilder(cmd).redirectErrorStream(true).start()
            emitLog("INFO", "ByeDPI", "Запущен на 127.0.0.1:1080 ($rawArgs)")
        } catch (e: Exception) {
            emitLog("ERROR", "ByeDPI", "Ошибка запуска: ${e.message}")
        }
    }

    private fun stopTunnelInternal(stopService: Boolean) {
        isRunning = false
        runCatching { TProxyService.TProxyStopService() }
        killProcessCleanly(singBoxProcess)
        singBoxProcess = null
        killProcessCleanly(byeDpiProcess)
        byeDpiProcess = null
        runCatching { tunInterface?.close() }
        tunInterface = null
        notifyState(false)
        if (stopService) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun notifyState(running: Boolean) {
        getSharedPreferences("vector_state", MODE_MULTI_PROCESS)
            .edit()
            .putBoolean(EXTRA_IS_RUNNING, running)
            .apply()

        sendBroadcast(Intent(ACTION_STATE_CHANGED).apply {
            setPackage(packageName)
            putExtra(EXTRA_IS_RUNNING, running)
        })
    }

    private fun emitLog(level: String, tag: String, msg: String) {
        sendBroadcast(Intent(ACTION_LOG).apply {
            setPackage(packageName)
            putExtra(EXTRA_LOG_LEVEL, level)
            putExtra(EXTRA_LOG_TAG, tag)
            putExtra(EXTRA_LOG_MSG, msg)
        })
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Volt Vector Tunnel",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Статус активного маршрутизатора Volt Vector"
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(statusText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Volt Vector")
            .setContentText(statusText)
            .setSmallIcon(R.drawable.ic_vector_tile)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        stopTunnelInternal(stopService = false)
        vpnExecutor.shutdownNow()
        super.onDestroy()
    }
}
