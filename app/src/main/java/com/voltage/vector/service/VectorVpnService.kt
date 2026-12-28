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
import android.util.Base64
import com.voltage.vector.MainActivity
import com.voltage.vector.R
import com.voltage.vector.data.SingBoxConfigBuilder
import com.voltage.vector.data.VectorRepository
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class VectorVpnService : VpnService() {

    companion object {
        const val ACTION_START = "com.voltage.vector.action.START"
        const val ACTION_STOP = "com.voltage.vector.action.STOP"
        const val ACTION_STATE_CHANGED = "com.voltage.vector.action.STATE_CHANGED"
        const val ACTION_LOG = "com.voltage.vector.action.LOG"

        const val EXTRA_IS_RUNNING = "extra_is_running"
        const val EXTRA_CONNECTED_SINCE = "extra_connected_since"
        const val EXTRA_SOCKS_PORT = "extra_socks_port"
        const val EXTRA_MODE = "extra_mode"
        const val EXTRA_NODE_NAME = "extra_node_name"
        const val EXTRA_BYEDPI_ARGS = "extra_byedpi_args"
        const val EXTRA_DNS = "extra_dns"
        const val EXTRA_MTU = "extra_mtu"
        const val EXTRA_ENABLE_IPV6 = "extra_enable_ipv6"
        const val EXTRA_SPLIT_MODE = "extra_split_mode"
        const val EXTRA_SPLIT_APPS = "extra_split_apps"
        const val EXTRA_SINGBOX_CONFIG = "extra_singbox_config"
        const val EXTRA_SINGBOX_CONFIG_PATH = "extra_singbox_config_path"

        const val EXTRA_LOG_LEVEL = "extra_log_level"
        const val EXTRA_LOG_TAG = "extra_log_tag"
        const val EXTRA_LOG_MSG = "extra_log_msg"

        private const val CHANNEL_ID = "volt_vector_vpn_channel"
        private const val NOTIFICATION_ID = 1001
        private val ANSI_REGEX = Regex("\u001B\\[[0-9;]*m")
        private val LOOPBACK_IPV4: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
    }

    private class ProcessHandle(
        val process: Process,
        val readerThread: Thread,
        private val lines: MutableList<String>,
        val serverStarted: AtomicBoolean = AtomicBoolean(false)
    ) {
        fun lastSummary(): String = synchronized(lines) {
            lines.lastOrNull {
                it.contains("FATAL", true) || it.contains("ERROR", true)
            } ?: lines.lastOrNull().orEmpty()
        }
    }

    private val vpnExecutor = Executors.newSingleThreadExecutor()
    private val runGeneration = AtomicInteger(0)
    @Volatile private var tunInterface: ParcelFileDescriptor? = null
    @Volatile private var byeDpiHandle: ProcessHandle? = null
    @Volatile private var singBoxHandle: ProcessHandle? = null
    @Volatile private var tproxyLogThread: Thread? = null
    @Volatile private var isRunning = false
    @Volatile private var activeSocksPort: Int = 0
    @Volatile private var lastSingBoxError: String = ""
    @Volatile private var lastByeDpiError: String = ""
    @Volatile private var lastProbeError: String = ""

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            return START_NOT_STICKY
        }

        when (intent.action) {
            ACTION_START -> {
                val repo = VectorRepository(this)
                val fallbackSettings by lazy { repo.loadSettings() }

                val mode = intent.getStringExtra(EXTRA_MODE) ?: fallbackSettings.routingMode.key
                val nodeName = intent.getStringExtra(EXTRA_NODE_NAME) ?: "Авто-пул"
                val byeDpiArgs = intent.getStringExtra(EXTRA_BYEDPI_ARGS)
                    ?: fallbackSettings.byeDpiArgs.ifBlank { "--disorder 1 --split 1+s --tlsrec 1+s" }
                val dns = intent.getStringExtra(EXTRA_DNS)
                    ?: fallbackSettings.dnsServer.ifBlank { "1.1.1.1" }
                val mtu = intent.getIntExtra(EXTRA_MTU, fallbackSettings.mtu).coerceIn(1200, 9000)
                val enableIpv6 = if (intent.hasExtra(EXTRA_ENABLE_IPV6)) {
                    intent.getBooleanExtra(EXTRA_ENABLE_IPV6, false)
                } else {
                    fallbackSettings.enableIpv6
                }
                val splitMode = intent.getStringExtra(EXTRA_SPLIT_MODE) ?: fallbackSettings.splitAppMode.key
                val splitApps = intent.getStringArrayListExtra(EXTRA_SPLIT_APPS)
                    ?: ArrayList(fallbackSettings.selectedAppPackages)
                val singBoxConfigPath = intent.getStringExtra(EXTRA_SINGBOX_CONFIG_PATH)
                val singBoxConfigExtra = intent.getStringExtra(EXTRA_SINGBOX_CONFIG)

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

                val gen = runGeneration.incrementAndGet()
                vpnExecutor.execute {
                    if (gen != runGeneration.get()) return@execute
                    val resolvedConfig = resolveSingBoxConfig(
                        configPath = singBoxConfigPath,
                        configExtra = singBoxConfigExtra,
                        repo = repo,
                        mode = mode
                    )
                    if (gen != runGeneration.get()) return@execute
                    startTunnel(
                        mode = mode,
                        byeDpiArgs = byeDpiArgs,
                        dns = dns,
                        mtu = mtu,
                        enableIpv6 = enableIpv6,
                        splitMode = splitMode,
                        splitApps = splitApps,
                        singBoxConfig = resolvedConfig,
                        startId = startId,
                        gen = gen
                    )
                }
            }
            ACTION_STOP -> {
                val gen = runGeneration.incrementAndGet()
                vpnExecutor.execute {
                    stopTunnelInternal(stopService = true, startId = startId, gen = gen)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        val gen = runGeneration.incrementAndGet()
        vpnExecutor.execute {
            emitLog("WARN", "VPN", "Система отозвала разрешение VPN — остановка туннеля")
            stopTunnelInternal(stopService = true, gen = gen)
        }
        super.onRevoke()
    }

    private fun resolveSingBoxConfig(
        configPath: String?,
        configExtra: String?,
        repo: VectorRepository,
        mode: String
    ): String? {
        if (!configPath.isNullOrBlank()) {
            val f = File(configPath)
            if (f.exists() && f.length() > 0) {
                return runCatching { f.readText() }.getOrNull()
            }
        }
        if (!configExtra.isNullOrBlank()) return configExtra

        // Фоллбэк (например, старт из плитки быстрых настроек) — пересобираем из актуальных настроек
        return runCatching {
            val settings = repo.loadSettings()
            val (subs, nodes) = repo.loadSubscriptionsAndNodes()
            val enabledSubIds = subs.filter { it.enabledInPool }.map { it.id }.toSet()
            val pool = nodes.filter { it.subscriptionId in enabledSubIds && it.enabledInPool }
            val result = SingBoxConfigBuilder.buildConfig(settings, pool)
            if (result.skippedNodeCount > 0) {
                emitLog("WARN", "Config", "Пропущено некорректных узлов: ${result.skippedNodeCount}")
            }
            result.json
        }.getOrElse {
            emitLog("ERROR", "Config", "Не удалось собрать конфиг: ${it.javaClass.simpleName}: ${it.message}")
            null
        }
    }

    private fun startTunnel(
        mode: String,
        byeDpiArgs: String,
        dns: String,
        mtu: Int,
        enableIpv6: Boolean,
        splitMode: String,
        splitApps: List<String>,
        singBoxConfig: String?,
        startId: Int,
        gen: Int
    ) {
        if (isRunning || tunInterface != null || singBoxHandle != null || byeDpiHandle != null) {
            stopTunnelInternal(stopService = false)
        }

        lastSingBoxError = ""
        lastByeDpiError = ""
        lastProbeError = ""

        var byeDpiPort = -1
        if (mode == "byedpi" || mode == "hybrid") {
            val candidatePort = pickFreePort(1080)
            val handle = startByeDpi(byeDpiArgs, candidatePort)
            if (handle != null && waitForLocalPort(candidatePort, handle, timeoutMs = 4000L, trustStdoutReady = false)) {
                byeDpiPort = candidatePort
            } else {
                handle?.let {
                    it.readerThread.join(400)
                    lastByeDpiError = it.lastSummary()
                    killProcessCleanly(it.process)
                }
                byeDpiHandle = null

                if (mode == "byedpi") {
                    val detail = lastByeDpiError.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
                    val probe = lastProbeError.takeIf { it.isNotBlank() }?.let { " [TCP: $it]" } ?: ""
                    emitLog("ERROR", "ByeDPI", "ByeDPI не смог открыть порт $candidatePort$detail$probe")
                    stopTunnelInternal(stopService = true, startId = startId, gen = gen)
                    return
                } else {
                    val detail = lastByeDpiError.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""
                    emitLog("WARN", "ByeDPI", "ByeDPI недоступен в гибридном режиме — маршруты ByeDPI пойдут напрямую$detail")
                }
            }
        }

        if (gen != runGeneration.get()) return

        val socksPort = run {
            val port = launchSingBoxWithRetry(singBoxConfig, byeDpiPort)
            if (port > 0) {
                if (mode == "byedpi") {
                    emitLog("INFO", "ByeDPI", "Связка sing-box → ByeDPI (QUIC UDP:443 заблокирован для YouTube/Discord)")
                }
                port
            } else if (mode == "byedpi" && byeDpiPort > 0) {
                val detail = lastSingBoxError.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
                emitLog("WARN", "sing-box", "sing-box недоступен в режиме ByeDPI$detail — прямой мост к ciadpi:$byeDpiPort")
                byeDpiPort
            } else {
                val detail = lastSingBoxError.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
                emitLog("ERROR", "sing-box", "Ядро не смогло открыть локальный SOCKS-порт$detail")
                stopTunnelInternal(stopService = true, startId = startId, gen = gen)
                return
            }
        }

        if (gen != runGeneration.get()) return

        val tunDns = dns.trim().takeIf { raw ->
            val parts = raw.split(".")
            parts.size == 4 && parts.all { p -> p.toIntOrNull()?.let { it in 0..255 } == true }
        } ?: "1.1.1.1"

        val builder = Builder()
            .setSession("Volt Vector")
            .setMtu(mtu)
            .addAddress("10.10.0.2", 30)
            .addRoute("0.0.0.0", 0)
            .addDnsServer(tunDns)

        val usingSingBox = singBoxHandle != null
        if (enableIpv6 || usingSingBox) {
            runCatching {
                builder.addAddress("fd00:10::2", 126)
                builder.addRoute("::", 0)
            }.onFailure {
                emitLog("WARN", "TUN", "IPv6-перехват не активирован: ${it.message}")
            }
        }

        when (splitMode) {
            "only" -> {
                if (splitApps.isNotEmpty()) {
                    splitApps.forEach { pkg ->
                        if (pkg != packageName) {
                            runCatching { builder.addAllowedApplication(pkg) }
                                .onFailure { emitLog("WARN", "TUN", "addAllowed($pkg): ${it.message}") }
                        }
                    }
                    emitLog("INFO", "TUN", "Режим only: ${splitApps.size} приложений (свой пакет исключён)")
                } else {
                    runCatching { builder.addDisallowedApplication(packageName) }
                        .onFailure { emitLog("ERROR", "TUN", "Не удалось исключить $packageName: ${it.message}") }
                }
            }
            "bypass" -> {
                runCatching { builder.addDisallowedApplication(packageName) }
                    .onSuccess { emitLog("INFO", "TUN", "Исключён свой пакет $packageName (bypass: ${splitApps.size})") }
                    .onFailure { emitLog("ERROR", "TUN", "Не удалось исключить $packageName: ${it.message}") }
                splitApps.forEach { pkg ->
                    runCatching { builder.addDisallowedApplication(pkg) }
                        .onFailure { emitLog("WARN", "TUN", "addDisallowed($pkg): ${it.message}") }
                }
            }
            else -> {
                runCatching { builder.addDisallowedApplication(packageName) }
                    .onSuccess { emitLog("INFO", "TUN", "Исключён свой пакет $packageName (режим $splitMode)") }
                    .onFailure { emitLog("ERROR", "TUN", "Не удалось исключить $packageName: ${it.message}") }
            }
        }

        val pfd = builder.establish()
        if (pfd == null) {
            emitLog("ERROR", "TUN", "Android не выдал TUN-интерфейс")
            stopTunnelInternal(stopService = true, startId = startId, gen = gen)
            return
        }
        tunInterface = pfd

        try {
            val tproxyLog = File(filesDir, "tproxy.log")
            runCatching { tproxyLog.writeText("") }

            val tproxyConf = File(filesDir, "tproxy.conf")
            tproxyConf.writeText(
                buildString {
                    appendLine("tunnel:")
                    appendLine("  mtu: $mtu")
                    appendLine("  ipv4: 10.10.0.2")
                    if (enableIpv6 || usingSingBox) {
                        appendLine("  ipv6: 'fd00:10::1'")
                    }
                    appendLine("socks5:")
                    appendLine("  port: $socksPort")
                    appendLine("  address: 127.0.0.1")
                    appendLine("  udp: 'udp'")
                    appendLine("misc:")
                    appendLine("  task-stack-size: 81920")
                    appendLine("  log-file: '${tproxyLog.absolutePath}'")
                    appendLine("  log-level: warn")
                }
            )

            TProxyService.TProxyStartService(tproxyConf.absolutePath, pfd.fd)
            isRunning = true
            activeSocksPort = socksPort
            startTproxyLogTailer(tproxyLog)
            emitLog("INFO", "Tunnel", "Мост TUN → 127.0.0.1:$socksPort активен (MTU $mtu, режим $mode)")
            notifyState(true)
        } catch (e: Throwable) {
            emitLog("ERROR", "TProxy", "Ошибка запуска туннеля: ${e.javaClass.simpleName}: ${e.message}")
            stopTunnelInternal(stopService = true, startId = startId, gen = gen)
        }
    }

    private fun startTproxyLogTailer(logFile: File) {
        tproxyLogThread?.interrupt()
        tproxyLogThread = thread(isDaemon = true, name = "tproxy-log") {
            var offset = 0L
            while (isRunning && !Thread.currentThread().isInterrupted) {
                runCatching {
                    if (logFile.exists() && logFile.length() > offset) {
                        RandomAccessFile(logFile, "r").use { raf ->
                            raf.seek(offset)
                            var line = raf.readLine()
                            while (line != null) {
                                val trimmed = line.trim()
                                if (trimmed.isNotEmpty()) {
                                    val level = if (trimmed.contains("E ", true) || trimmed.contains("error", true)) {
                                        "ERROR"
                                    } else {
                                        "WARN"
                                    }
                                    emitLog(level, "TProxy", trimmed.take(220))
                                }
                                line = raf.readLine()
                            }
                            offset = raf.filePointer
                        }
                    }
                }
                try {
                    Thread.sleep(500L)
                } catch (_: InterruptedException) {
                    break
                }
            }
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
        }.getOrDefault(if (preferred > 0) preferred else 10808)
    }

    private fun patchSingBoxConfig(configJson: String, socksPort: Int, byeDpiPort: Int): String {
        return runCatching {
            val root = JSONObject(configJson)
            val inbounds = root.optJSONArray("inbounds")
            if (inbounds != null && inbounds.length() > 0) {
                inbounds.getJSONObject(0).put("listen_port", socksPort)
            }
            val outbounds = root.optJSONArray("outbounds")
            if (outbounds != null) {
                for (i in 0 until outbounds.length()) {
                    val ob = outbounds.optJSONObject(i) ?: continue
                    if (ob.optString("tag") == "byedpi") {
                        if (byeDpiPort > 0) {
                            ob.put("server_port", byeDpiPort)
                        } else {
                            // Если ByeDPI не запустился в гибридном режиме — направляем этот outbound напрямую
                            outbounds.put(
                                i,
                                JSONObject().apply {
                                    put("type", "direct")
                                    put("tag", "byedpi")
                                }
                            )
                        }
                    }
                }
            }
            root.toString(2)
        }.getOrDefault(configJson)
    }

    private fun checkSingBoxConfig(binary: File, configFile: File): String? {
        return runCatching {
            val proc = ProcessBuilder(
                binary.absolutePath,
                "check",
                "-c", configFile.absolutePath,
                "-D", filesDir.absolutePath
            ).redirectErrorStream(true).start()
            val outBuilder = StringBuilder()
            val reader = thread(isDaemon = true, name = "singbox-check") {
                runCatching {
                    val text = proc.inputStream.bufferedReader().use { it.readText() }
                    synchronized(outBuilder) { outBuilder.append(text) }
                }
            }
            val finished = proc.waitFor(5, TimeUnit.SECONDS)
            if (!finished) {
                killProcessCleanly(proc)
                reader.join(300)
                return@runCatching "Таймаут проверки конфига sing-box"
            }
            reader.join(500)
            val out = synchronized(outBuilder) { outBuilder.toString() }
                .replace(ANSI_REGEX, "")
                .trim()
            if (proc.exitValue() != 0) {
                out.lineSequence().lastOrNull { it.isNotBlank() }?.take(220)
                    ?: "sing-box check завершился с кодом ${proc.exitValue()}"
            } else {
                null
            }
        }.getOrElse { "Не удалось запустить sing-box check: ${it.javaClass.simpleName}: ${it.message}" }
    }

    private fun launchSingBoxWithRetry(configJson: String?, byeDpiPort: Int): Int {
        val binary = File(applicationInfo.nativeLibraryDir, "libsingbox.so")
        if (!binary.exists()) {
            lastSingBoxError = "libsingbox.so не найден в APK"
            emitLog("ERROR", "sing-box", lastSingBoxError)
            return -1
        }
        val configFile = File(filesDir, "singbox_config.json")
        if (configJson.isNullOrBlank() && !configFile.exists()) {
            lastSingBoxError = "Конфиг sing-box отсутствует"
            emitLog("ERROR", "sing-box", lastSingBoxError)
            return -1
        }

        val baseConfig = configJson ?: runCatching { configFile.readText() }.getOrNull().orEmpty()
        if (baseConfig.isBlank()) {
            lastSingBoxError = "Конфиг sing-box пуст"
            emitLog("ERROR", "sing-box", lastSingBoxError)
            return -1
        }

        // Проверяем конфиг один раз, чтобы мгновенно показать точную причину ошибки в журнале
        configFile.writeText(patchSingBoxConfig(baseConfig, 10808, byeDpiPort))
        val checkErr = checkSingBoxConfig(binary, configFile)
        if (checkErr != null) {
            lastSingBoxError = checkErr
            emitLog("ERROR", "sing-box", "Ошибка конфига: $checkErr")
            return -1
        }

        val firstPort = pickFreePort(10808)
        val secondPort = pickFreePort(0)
        val candidates = listOf(firstPort, secondPort).distinct()

        for (port in candidates) {
            lastProbeError = ""
            val handle = startSingBox(binary, configFile, baseConfig, port, byeDpiPort)
            if (handle != null && waitForLocalPort(port, handle, timeoutMs = 8000L, trustStdoutReady = true)) {
                return port
            }
            if (handle != null) {
                if (handle.process.isAlive) {
                    killProcessCleanly(handle.process)
                }
                runCatching { handle.readerThread.join(400) }
                val summary = handle.lastSummary()
                if (summary.isNotBlank()) {
                    lastSingBoxError = summary
                } else if (!handle.process.isAlive) {
                    lastSingBoxError = "Процесс завершился с кодом ${handle.process.exitValue()}"
                }
                if (lastProbeError.isNotBlank()) {
                    emitLog("WARN", "Probe", "Порт 127.0.0.1:$port не прошёл TCP-проверку: $lastProbeError")
                }
            }
            singBoxHandle = null
        }
        return -1
    }

    private fun waitForLocalPort(
        port: Int,
        handle: ProcessHandle,
        timeoutMs: Long,
        trustStdoutReady: Boolean
    ): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        var stdoutReadyAt = 0L

        while (System.currentTimeMillis() < deadline) {
            if (!handle.process.isAlive) return false
            val probeResult = runCatching {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(LOOPBACK_IPV4, port), 250)
                }
            }
            if (probeResult.isSuccess) {
                return true
            }
            val err = probeResult.exceptionOrNull()
            if (err != null) {
                lastProbeError = "${err.javaClass.simpleName}: ${err.message}"
            }

            if (trustStdoutReady && handle.serverStarted.get() && handle.process.isAlive) {
                val now = System.currentTimeMillis()
                if (stdoutReadyAt == 0L) {
                    stdoutReadyAt = now
                } else if (now - stdoutReadyAt >= 600L) {
                    emitLog(
                        "WARN",
                        "Probe",
                        "TCP-проверка 127.0.0.1:$port не ответила ($lastProbeError), но sing-box подтвердил старт — продолжаем"
                    )
                    return true
                }
            }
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

    private fun ensureAndroidCaBundle(): File? {
        val outFile = File(filesDir, "android_ca_bundle.pem")
        if (outFile.exists() && outFile.length() > 1024L) {
            return outFile
        }
        return runCatching {
            val ks = KeyStore.getInstance("AndroidCAStore")
            ks.load(null, null)
            val sb = StringBuilder(256 * 1024)
            var count = 0
            val aliases = ks.aliases()
            while (aliases.hasMoreElements()) {
                val alias = aliases.nextElement()
                val cert = ks.getCertificate(alias) as? X509Certificate ?: continue
                val b64 = Base64.encodeToString(cert.encoded, Base64.DEFAULT).trim()
                sb.append("-----BEGIN CERTIFICATE-----\n")
                sb.append(b64)
                sb.append("\n-----END CERTIFICATE-----\n")
                count++
            }
            if (count > 0) {
                outFile.writeText(sb.toString())
                emitLog("INFO", "TLS", "Экспортировано корневых сертификатов Android: $count")
                outFile
            } else {
                null
            }
        }.onFailure {
            emitLog("WARN", "TLS", "Не удалось прочитать AndroidCAStore: ${it.message}")
        }.getOrNull()
    }

    private fun applyCaEnv(pb: ProcessBuilder) {
        val env = pb.environment()
        val bundle = ensureAndroidCaBundle()
        if (bundle != null && bundle.exists() && bundle.length() > 0) {
            env["SSL_CERT_FILE"] = bundle.absolutePath
        }
        val caDir = listOf(
            "/apex/com.android.conscrypt/cacerts",
            "/system/etc/security/cacerts"
        ).firstOrNull { File(it).isDirectory }
        if (caDir != null) {
            env["SSL_CERT_DIR"] = caDir
        }
    }

    private fun startSingBox(
        binary: File,
        configFile: File,
        baseConfig: String,
        port: Int,
        byeDpiPort: Int
    ): ProcessHandle? {
        configFile.writeText(patchSingBoxConfig(baseConfig, port, byeDpiPort))
        return try {
            singBoxHandle?.let { killProcessCleanly(it.process) }
            val pb = ProcessBuilder(
                binary.absolutePath,
                "run",
                "-c", configFile.absolutePath,
                "-D", filesDir.absolutePath
            ).redirectErrorStream(true)
            applyCaEnv(pb)
            val proc = pb.start()

            val lines = mutableListOf<String>()
            val serverStarted = AtomicBoolean(false)
            val reader = thread(isDaemon = true, name = "singbox-log") {
                runCatching {
                    proc.inputStream.bufferedReader().forEachLine { line ->
                        val trimmed = line.replace(ANSI_REGEX, "").trim()
                        if (trimmed.isNotEmpty()) {
                            if (
                                (trimmed.contains("tcp server started at", true) && trimmed.contains(":$port")) ||
                                trimmed.contains("sing-box started (", true)
                            ) {
                                serverStarted.set(true)
                            }
                            synchronized(lines) {
                                if (lines.size >= 40) lines.removeAt(0)
                                lines.add(trimmed.take(220))
                            }
                            val level = when {
                                trimmed.startsWith("ERROR", true) || trimmed.startsWith("FATAL", true) -> "ERROR"
                                trimmed.startsWith("WARN", true) -> "WARN"
                                trimmed.startsWith("DEBUG", true) -> {
                                    val useful = listOf(
                                        "unavailable", "available", "handshake", "reality",
                                        "x509", "refused", "reset", "timeout", "selected", "denied"
                                    ).any { trimmed.contains(it, ignoreCase = true) }
                                    if (!useful) return@forEachLine
                                    "INFO"
                                }
                                else -> "INFO"
                            }
                            emitLog(level, "sing-box", trimmed.take(220))
                        }
                    }
                }
            }

            val handle = ProcessHandle(proc, reader, lines, serverStarted)
            singBoxHandle = handle
            emitLog("INFO", "sing-box", "Запуск ядра на порту $port...")
            handle
        } catch (e: Exception) {
            lastSingBoxError = "${e.javaClass.simpleName}: ${e.message}"
            emitLog("ERROR", "sing-box", "Сбой запуска: $lastSingBoxError")
            null
        }
    }

    private fun startByeDpi(rawArgs: String, port: Int): ProcessHandle? {
        val binary = File(applicationInfo.nativeLibraryDir, "libciadpi.so")
        if (!binary.exists()) {
            lastByeDpiError = "libciadpi.so не найден в APK"
            emitLog("WARN", "ByeDPI", lastByeDpiError)
            return null
        }
        return try {
            byeDpiHandle?.let { killProcessCleanly(it.process) }
            val effectiveArgs = rawArgs.trim().ifBlank { "--disorder 1 --split 1+s --tlsrec 1+s" }
            val extraArgs = effectiveArgs.split(Regex("\\s+"))
                .map { it.trim('"', '\'') }
                .filter { it.isNotBlank() }
            val cmd = mutableListOf(
                binary.absolutePath,
                "--ip", "127.0.0.1",
                "--port", port.toString()
            )
            cmd.addAll(extraArgs)
            val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()

            val lines = mutableListOf<String>()
            val reader = thread(isDaemon = true, name = "byedpi-log") {
                runCatching {
                    proc.inputStream.bufferedReader().forEachLine { line ->
                        val trimmed = line.replace(ANSI_REGEX, "").trim()
                        if (trimmed.isNotEmpty()) {
                            synchronized(lines) {
                                if (lines.size >= 30) lines.removeAt(0)
                                lines.add(trimmed.take(220))
                            }
                            val level = when {
                                trimmed.contains("error", true) || trimmed.contains("fail", true) -> "ERROR"
                                trimmed.contains("warn", true) -> "WARN"
                                else -> "INFO"
                            }
                            emitLog(level, "ByeDPI", trimmed.take(220))
                        }
                    }
                }
            }

            val handle = ProcessHandle(proc, reader, lines)
            byeDpiHandle = handle
            emitLog("INFO", "ByeDPI", "Запущен на 127.0.0.1:$port ($rawArgs)")
            handle
        } catch (e: Exception) {
            lastByeDpiError = "${e.javaClass.simpleName}: ${e.message}"
            emitLog("ERROR", "ByeDPI", "Ошибка запуска: $lastByeDpiError")
            null
        }
    }

    private fun stopTunnelInternal(stopService: Boolean, startId: Int = -1, gen: Int = -1) {
        isRunning = false
        activeSocksPort = 0
        tproxyLogThread?.interrupt()
        tproxyLogThread = null
        runCatching { TProxyService.TProxyStopService() }
        killProcessCleanly(singBoxHandle?.process)
        singBoxHandle = null
        killProcessCleanly(byeDpiHandle?.process)
        byeDpiHandle = null
        runCatching { tunInterface?.close() }
        tunInterface = null
        notifyState(false)
        if (stopService && (gen == -1 || gen == runGeneration.get())) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            if (startId >= 0) {
                stopSelfResult(startId)
            } else {
                stopSelf()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun notifyState(running: Boolean) {
        val connectedSince = if (running) System.currentTimeMillis() else 0L
        val socksPort = if (running) activeSocksPort else 0
        getSharedPreferences("vector_state", MODE_MULTI_PROCESS)
            .edit()
            .putBoolean(EXTRA_IS_RUNNING, running)
            .putLong(EXTRA_CONNECTED_SINCE, connectedSince)
            .putInt(EXTRA_SOCKS_PORT, socksPort)
            .commit()

        sendBroadcast(Intent(ACTION_STATE_CHANGED).apply {
            setPackage(packageName)
            putExtra(EXTRA_IS_RUNNING, running)
            putExtra(EXTRA_CONNECTED_SINCE, connectedSince)
            putExtra(EXTRA_SOCKS_PORT, socksPort)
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
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, VectorVpnService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Volt Vector")
            .setContentText(statusText)
            .setSmallIcon(R.drawable.ic_vector_tile)
            .setContentIntent(openIntent)
            .addAction(
                Notification.Action.Builder(
                    null,
                    "Отключить",
                    stopIntent
                ).build()
            )
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        stopTunnelInternal(stopService = false)
        vpnExecutor.shutdownNow()
        super.onDestroy()
    }
}
