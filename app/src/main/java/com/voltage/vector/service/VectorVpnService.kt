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
import java.io.File

class VectorVpnService : VpnService() {

    companion object {
        const val ACTION_START = "com.voltage.vector.action.START"
        const val ACTION_STOP = "com.voltage.vector.action.STOP"
        const val ACTION_STATE_CHANGED = "com.voltage.vector.action.STATE_CHANGED"
        const val EXTRA_IS_RUNNING = "extra_is_running"
        const val EXTRA_MODE = "extra_mode"
        const val EXTRA_NODE_NAME = "extra_node_name"
        const val EXTRA_BYEDPI_ARGS = "extra_byedpi_args"
        const val EXTRA_DNS = "extra_dns"
        const val EXTRA_MTU = "extra_mtu"
        const val EXTRA_SPLIT_MODE = "extra_split_mode"
        const val EXTRA_SPLIT_APPS = "extra_split_apps"

        private const val CHANNEL_ID = "volt_vector_vpn_channel"
        private const val NOTIFICATION_ID = 1001
    }

    private var tunInterface: ParcelFileDescriptor? = null
    private var byeDpiProcess: Process? = null
    private var isRunning = false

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
                startTunnel(mode, nodeName, byeDpiArgs, dns, mtu, splitMode, splitApps)
            }
            ACTION_STOP -> stopTunnel()
        }
        return START_STICKY
    }

    private fun startTunnel(
        mode: String,
        nodeName: String,
        byeDpiArgs: String,
        dns: String,
        mtu: Int,
        splitMode: String,
        splitApps: List<String>
    ) {
        if (isRunning) return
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

        if (mode == "byedpi" || mode == "hybrid") {
            startByeDpi(byeDpiArgs)
        }

        val builder = Builder()
            .setSession("Volt Vector")
            .setMtu(mtu)
            .addAddress("10.10.0.2", 30)
            .addDnsServer(dns)

        when (splitMode) {
            "only" -> {
                if (splitApps.isNotEmpty()) {
                    splitApps.forEach { pkg ->
                        runCatching { builder.addAllowedApplication(pkg) }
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

        tunInterface = builder.establish()
        isRunning = tunInterface != null
        notifyState(isRunning)
    }

    private fun startByeDpi(rawArgs: String) {
        val binary = File(applicationInfo.nativeLibraryDir, "libciadpi.so")
        if (!binary.exists()) return

        try {
            byeDpiProcess?.destroy()
            val extraArgs = rawArgs.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            val cmd = mutableListOf(
                binary.absolutePath,
                "--ip", "127.0.0.1",
                "--port", "1080"
            )
            cmd.addAll(extraArgs)
            byeDpiProcess = ProcessBuilder(cmd).redirectErrorStream(true).start()
        } catch (_: Exception) {
        }
    }

    private fun stopTunnel() {
        isRunning = false
        runCatching { byeDpiProcess?.destroy() }
        byeDpiProcess = null
        runCatching { tunInterface?.close() }
        tunInterface = null
        notifyState(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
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
        stopTunnel()
        super.onDestroy()
    }
}
