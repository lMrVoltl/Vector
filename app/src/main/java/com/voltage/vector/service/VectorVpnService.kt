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
import java.io.File

class VectorVpnService : VpnService() {

    companion object {
        const val ACTION_START = "com.voltage.vector.action.START"
        const val ACTION_STOP = "com.voltage.vector.action.STOP"
        const val ACTION_STATE_CHANGED = "com.voltage.vector.action.STATE_CHANGED"
        const val EXTRA_IS_RUNNING = "extra_is_running"
        const val EXTRA_MODE = "extra_mode"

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
                startTunnel(mode)
            }
            ACTION_STOP -> {
                stopTunnel()
            }
        }
        return START_STICKY
    }

    private fun startTunnel(mode: String) {
        if (isRunning) return
        createNotificationChannel()
        val notification = buildNotification("Подключено • Режим: $mode")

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
            startByeDpi()
        }

        val builder = Builder()
            .setSession("Volt Vector")
            .setMtu(1500)
            .addAddress("10.10.0.2", 30)
            .addDnsServer("1.1.1.1")

        try {
            builder.addDisallowedApplication(packageName)
        } catch (_: Exception) {
        }

        tunInterface = builder.establish()
        isRunning = tunInterface != null
        notifyState(isRunning)
    }

    private fun startByeDpi() {
        val libDir = applicationInfo.nativeLibraryDir
        val binary = File(libDir, "libciadpi.so")
        if (!binary.exists()) return

        try {
            byeDpiProcess?.destroy()
            val pb = ProcessBuilder(
                binary.absolutePath,
                "--ip", "127.0.0.1",
                "--port", "1080",
                "--split", "1",
                "--disorder", "1"
            )
            pb.redirectErrorStream(true)
            byeDpiProcess = pb.start()
        } catch (_: Exception) {
        }
    }

    private fun stopTunnel() {
        isRunning = false
        try {
            byeDpiProcess?.destroy()
            byeDpiProcess = null
        } catch (_: Exception) {
        }
        try {
            tunInterface?.close()
            tunInterface = null
        } catch (_: Exception) {
        }
        notifyState(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notifyState(running: Boolean) {
        getSharedPreferences("vector_state", MODE_MULTI_PROCESS)
            .edit()
            .putBoolean(EXTRA_IS_RUNNING, running)
            .apply()

        val broadcast = Intent(ACTION_STATE_CHANGED).apply {
            setPackage(packageName)
            putExtra(EXTRA_IS_RUNNING, running)
        }
        sendBroadcast(broadcast)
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
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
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
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        stopTunnel()
        super.onDestroy()
    }
}
