package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R
import com.example.data.AppPreferences
import com.example.network.NetworkUtils
import com.example.security.QrCodeGenerator
import com.example.security.SelfSignedCertGenerator
import com.example.server.DeviceHubRegistry
import com.example.server.LocalHttpServer
import com.example.server.ServerConfig
import com.example.storage.StorageMount
import com.example.storage.VirtualStorage
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class ServerService : Service() {

    companion object {
        const val ACTION_START = "com.example.action.START_SERVER"
        const val ACTION_STOP = "com.example.action.STOP_SERVER"
        const val ACTION_RESTART = "com.example.action.RESTART_SERVER"
        const val ACTION_REFRESH_NETWORK = "com.example.action.REFRESH_NETWORK"
        const val ACTION_ROTATE_QR = "com.example.action.ROTATE_QR"
        const val ACTION_REVOKE_SESSIONS = "com.example.action.REVOKE_SESSIONS"
        const val ACTION_CLEAR_HISTORY = "com.example.action.CLEAR_HISTORY"
        private const val CHANNEL_ID = "steeldrop_server"
        private const val NOTIFICATION_ID = 1042
        private const val PREFS_SERVICE_STATE = "servy_service_state"
        private const val KEY_DESIRED_RUNNING = "desired_running"
        private const val KEY_DESIRED_PORT = "desired_port"
        private const val WAKELOCK_TIMEOUT_MS = 6L * 60L * 60L * 1000L
        private const val WAKELOCK_RENEW_INTERVAL_MS = 30L * 60L * 1000L
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverJob: Job? = null
    private var netMonitorJob: Job? = null
    private var httpServer: LocalHttpServer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var lastWakeLockAcquireAtMs: Long = 0L
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var deviceRegistry: DeviceHubRegistry? = null

    @Volatile
    private var activeMounts: List<StorageMount> = emptyList()

    @Volatile
    private var activeExcludedPaths: Set<String> = emptySet()

    @Volatile
    private var activeThemeMode: String = "system"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        registerNetworkWatcher()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                setDesiredRunning(false)
                stopServerAndSelf()
                return START_NOT_STICKY
            }
            ACTION_RESTART -> {
                setDesiredRunning(true)
                startForegroundCompat(getString(R.string.notif_restarting_server))
                restartServer()
                return START_STICKY
            }
            ACTION_REFRESH_NETWORK -> {
                if (httpServer != null) {
                    serviceScope.launch { onNetChanged() }
                    return START_STICKY
                } else {
                    stopSelf()
                    return START_NOT_STICKY
                }
            }
            ACTION_ROTATE_QR -> {
                val srv = httpServer
                if (srv != null) {
                    srv.rotateQrToken()
                    return START_STICKY
                } else {
                    stopSelf()
                    return START_NOT_STICKY
                }
            }
            ACTION_REVOKE_SESSIONS -> {
                val srv = httpServer
                if (srv != null) {
                    srv.revokeAllSessions()
                    return START_STICKY
                } else {
                    stopSelf()
                    return START_NOT_STICKY
                }
            }
            ACTION_CLEAR_HISTORY -> {
                deviceRegistry?.clearActivityHistory()
                ServerStateHolder.clearActivities()
                if (httpServer == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                return START_STICKY
            }
            ACTION_START -> {
                setDesiredRunning(true)
                startForegroundCompat(getString(R.string.notif_starting_server))
                startServer(preservePort = false)
                return START_STICKY
            }
            null -> {
                // System START_STICKY restart after memory kill: always promote to foreground first,
                // then verify desired_running synchronously before restoring the server on the same port.
                startForegroundCompat(getString(R.string.notif_starting_server))
                if (!isDesiredRunning()) {
                    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return START_NOT_STICKY
                }
                val savedPort = getSavedDesiredPort().takeIf { it in 1024..65535 }
                startServer(preservePort = savedPort != null, preservedPort = savedPort)
                return START_STICKY
            }
            else -> {
                return if (httpServer != null || isDesiredRunning()) START_STICKY else START_NOT_STICKY
            }
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (isDesiredRunning() && httpServer != null) {
            acquireLocks()
            val text = if (ServerStateHolder.state.value.displayUrl != null) {
                getString(R.string.notif_serving_active)
            } else {
                getString(R.string.notif_waiting_network)
            }
            startForegroundCompat(text)
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            super.onTimeout(startId, fgsType)
        }
        setDesiredRunning(false)
        stopServerInternal()
        ServerStateHolder.update {
            it.copy(
                status = ServerStatus.STOPPED,
                certFingerprint = null,
                sessionToken = null,
                qrTokenExpiresAtMs = 0L,
                activeConnections = 0,
                activeSessions = 0,
                onlineDevicesCount = 0,
                errorMessage = getString(R.string.server_timeout_paused),
            )
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        unregisterNetworkWatcher()
        stopServerInternal()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun serviceStatePrefs() =
        applicationContext.getSharedPreferences(PREFS_SERVICE_STATE, Context.MODE_PRIVATE)

    private fun setDesiredRunning(running: Boolean, port: Int? = null) {
        runCatching {
            val editor = serviceStatePrefs().edit().putBoolean(KEY_DESIRED_RUNNING, running)
            if (!running) {
                editor.remove(KEY_DESIRED_PORT)
            } else if (port != null && port in 1024..65535) {
                editor.putInt(KEY_DESIRED_PORT, port)
            }
            editor.commit()
        }
    }

    private fun isDesiredRunning(): Boolean =
        runCatching { serviceStatePrefs().getBoolean(KEY_DESIRED_RUNNING, false) }.getOrDefault(false)

    private fun getSavedDesiredPort(): Int =
        runCatching { serviceStatePrefs().getInt(KEY_DESIRED_PORT, -1) }.getOrDefault(-1)

    private fun startForegroundCompat(subtitle: String) {
        val notification = buildNotification(subtitle)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun restartServer() {
        val prevRunningPort = httpServer?.actualPort
        stopServerInternal()
        startServer(preservePort = true, preservedPort = prevRunningPort)
    }

    private fun startServer(preservePort: Boolean = false, preservedPort: Int? = null) {
        if (httpServer != null) return
        ServerStateHolder.update {
            it.copy(status = ServerStatus.STARTING, errorMessage = null)
        }

        serverJob?.cancel()
        serverJob = serviceScope.launch {
            try {
                val prefs = AppPreferences(applicationContext)
                val settings = prefs.ensurePasscodeInitialized()
                activeMounts = VirtualStorage.buildMounts(applicationContext, settings)
                activeExcludedPaths = settings.excludedPaths
                activeThemeMode = settings.themeMode

                val currentState = ServerStateHolder.state.value
                val targetPort = when {
                    preservePort && preservedPort != null && preservedPort in 1024..65535 &&
                        (settings.rotatePortOnStart || preservedPort == settings.port) -> preservedPort
                    settings.rotatePortOnStart -> {
                        val candidate = currentState.port
                        if (candidate in 1024..65535 &&
                            candidate != currentState.lastBoundPort &&
                            candidate != 8443 &&
                            candidate != 8080
                        ) {
                            candidate
                        } else {
                            NetworkUtils.findAvailableRandomPort(excludePort = currentState.lastBoundPort)
                        }
                    }
                    else -> settings.port
                }

                val addresses = NetworkUtils.getLocalAddresses(applicationContext)
                val tlsIdentity = if (settings.encryptionEnabled) {
                    SelfSignedCertGenerator.getOrCreateIdentity(
                        sanIps = addresses.map { it.ip },
                        forceRotate = !preservePort,
                    )
                } else {
                    null
                }

                val startupSessionToken = QrCodeGenerator.generateSessionToken()
                val qrTtlMs = 5L * 60_000L

                val storage = VirtualStorage(
                    contentResolver = applicationContext.contentResolver,
                    mountsProvider = { activeMounts },
                    excludedPathsProvider = { activeExcludedPaths },
                    stagingDir = applicationContext.cacheDir,
                )
                val audioBridge = com.example.server.AndroidMediaAudioBridge(
                    storage = storage,
                    cacheDir = applicationContext.cacheDir,
                )

                val registry = DeviceHubRegistry(
                    persistFile = File(applicationContext.filesDir, "servy_devices.json"),
                    phoneNameProvider = { Build.MODEL?.takeIf { it.isNotBlank() } ?: "This Phone" },
                    onStateChanged = { total, online ->
                        ServerStateHolder.update {
                            it.copy(registeredDevicesCount = total, onlineDevicesCount = online)
                        }
                    },
                    onTelemetryChanged = { telemetry ->
                        ServerStateHolder.updateHubTelemetry(telemetry)
                    },
                ).also { deviceRegistry = it }

                val initialSnapshots = registry.listSnapshots(emptyList(), System.currentTimeMillis())
                val initialCustomCount = (initialSnapshots.size - 1).coerceAtLeast(0)
                ServerStateHolder.update {
                    it.copy(
                        registeredDevicesCount = initialCustomCount,
                        onlineDevicesCount = 0,
                        hubTelemetry = registry.buildTelemetrySnapshot(),
                    )
                }

                val server = LocalHttpServer(
                    config = ServerConfig(
                        port = targetPort,
                        encrypted = settings.encryptionEnabled,
                        passcodeEnabled = settings.passcodeEnabled,
                        passcodeHash = settings.passcodeHash,
                        passcodeSalt = settings.passcodeSalt,
                        allowRemoteWrites = !settings.readOnlyMode,
                        tlsIdentity = tlsIdentity,
                        startupSessionToken = startupSessionToken,
                        qrTokenTtlMs = qrTtlMs,
                        singleUseQrToken = true,
                    ),
                    storage = storage,
                    canWriteProvider = { virtualPath ->
                        val mounts = activeMounts
                        if (mounts.isEmpty()) false
                        else if (mounts.size == 1 && !mounts.first().isSingleFile && VirtualStorage.normalizeVirtualPath(mounts.first().parentPath) == "/") true
                        else virtualPath.trim('/').isNotEmpty() && (storage.stat(virtualPath)?.isDirectory == true)
                    },
                    mediaAudioBridge = audioBridge,
                    defaultThemeProvider = { activeThemeMode },
                    onActiveConnectionsChanged = { count ->
                        ServerStateHolder.update { it.copy(activeConnections = count) }
                    },
                    onActiveSessionsChanged = { count ->
                        ServerStateHolder.update { it.copy(activeSessions = count) }
                    },
                    onQrTokenChanged = { nextToken ->
                        ServerStateHolder.update {
                            it.copy(
                                sessionToken = nextToken,
                                qrTokenExpiresAtMs = if (nextToken != null) System.currentTimeMillis() + qrTtlMs else 0L,
                            )
                        }
                    },
                    onActivity = { activity ->
                        ServerStateHolder.addActivity(activity)
                    },
                    onBytesTransferred = { delta ->
                        ServerStateHolder.addBytes(delta)
                    },
                    addressesProvider = { NetworkUtils.getLocalAddresses(applicationContext) },
                    deviceRegistry = registry,
                    cacheDir = applicationContext.cacheDir,
                )

                server.start()
                httpServer = server
                setDesiredRunning(true, port = server.actualPort)
                acquireLocks()

                ServerStateHolder.update { current ->
                    val currentIp = current.activeAddress?.ip
                    val nextIdx = addresses.indexOfFirst { it.ip == currentIp }.takeIf { it >= 0 } ?: 0
                    current.copy(
                        status = ServerStatus.RUNNING,
                        port = server.actualPort,
                        lastBoundPort = server.actualPort,
                        encrypted = settings.encryptionEnabled,
                        certFingerprint = tlsIdentity?.sha256Fingerprint,
                        sessionToken = startupSessionToken,
                        qrTokenExpiresAtMs = System.currentTimeMillis() + qrTtlMs,
                        activeSessions = 0,
                        readOnlyMode = settings.readOnlyMode,
                        addresses = addresses,
                        selectedAddressIndex = nextIdx,
                        errorMessage = null,
                    )
                }

                val liveUrl = ServerStateHolder.state.value.displayUrl ?: "Port ${server.actualPort}"
                val phoneRoots = storage.listDirectory("/").getOrNull()?.map { it.name } ?: emptyList()
                registry.recordServerLifecycle(running = true, endpointUrl = liveUrl, phoneRoots = phoneRoots)
                val notifText = if (ServerStateHolder.state.value.displayUrl != null) {
                    getString(R.string.notif_serving_active)
                } else {
                    getString(R.string.notif_waiting_network)
                }
                updateNotification(notifText)
                startHotspotIpMonitor()
            } catch (t: Throwable) {
                setDesiredRunning(false)
                stopServerInternal()
                ServerStateHolder.update {
                    it.copy(
                        status = ServerStatus.ERROR,
                        sessionToken = null,
                        qrTokenExpiresAtMs = 0L,
                        activeSessions = 0,
                        errorMessage = t.message ?: "Unable to start server on port",
                    )
                }
                ServiceCompat.stopForeground(this@ServerService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun stopServerAndSelf() {
        setDesiredRunning(false)
        val lastPort = httpServer?.actualPort ?: ServerStateHolder.state.value.lastBoundPort
        stopServerInternal()
        serviceScope.launch {
            val settings = runCatching { AppPreferences(applicationContext).settingsFlow.first() }.getOrNull()
            val nextPreviewPort = if (settings?.rotatePortOnStart != false) {
                NetworkUtils.findAvailableRandomPort(excludePort = lastPort)
            } else {
                settings.port
            }
            val refreshedAddrs = NetworkUtils.getLocalAddresses(applicationContext)
            ServerStateHolder.refreshAddresses(refreshedAddrs)
            ServerStateHolder.update {
                it.copy(
                    status = ServerStatus.STOPPED,
                    port = nextPreviewPort,
                    lastBoundPort = lastPort,
                    certFingerprint = null,
                    sessionToken = null,
                    qrTokenExpiresAtMs = 0L,
                    activeConnections = 0,
                    activeSessions = 0,
                    onlineDevicesCount = 0,
                    errorMessage = null,
                )
            }
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun stopServerInternal() {
        netMonitorJob?.cancel()
        netMonitorJob = null
        runCatching { deviceRegistry?.closeAllSessions() }
        runCatching {
            deviceRegistry?.recordServerLifecycle(
                running = false,
                endpointUrl = "",
                phoneRoots = activeMounts.map { it.name },
            )
        }
        deviceRegistry = null
        runCatching { httpServer?.close() }
        httpServer = null
        releaseLocks()
    }

    private fun startHotspotIpMonitor() {
        netMonitorJob?.cancel()
        netMonitorJob = serviceScope.launch {
            var lastIps = ServerStateHolder.state.value.addresses.map { it.ip }
            while (isActive && httpServer != null) {
                delay(3_000)
                val current = NetworkUtils.getLocalAddresses(applicationContext)
                val currentIps = current.map { it.ip }
                if (currentIps != lastIps) {
                    lastIps = currentIps
                    onNetChanged()
                }
                val now = System.currentTimeMillis()
                if (wakeLock?.isHeld != true ||
                    wifiLock?.isHeld != true ||
                    now - lastWakeLockAcquireAtMs >= WAKELOCK_RENEW_INTERVAL_MS
                ) {
                    acquireLocks()
                }
            }
        }
    }

    private fun acquireLocks() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            val wl = wakeLock ?: pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Servy::ServerWakeLock").apply {
                setReferenceCounted(false)
            }.also { wakeLock = it }
            wl.acquire(WAKELOCK_TIMEOUT_MS)
            lastWakeLockAcquireAtMs = System.currentTimeMillis()
        }
        runCatching {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            val wfl = wifiLock ?: wm.createWifiLock(mode, "Servy::WifiLock").apply {
                setReferenceCounted(false)
            }.also { wifiLock = it }
            if (!wfl.isHeld) {
                wfl.acquire()
            }
        }
    }

    private fun releaseLocks() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
            wakeLock = null
            lastWakeLockAcquireAtMs = 0L
        }
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
            wifiLock = null
        }
    }

    private fun registerNetworkWatcher() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = onNetChanged()
            override fun onLost(network: Network) = onNetChanged()
        }
        networkCallback = cb
        runCatching {
            cm.registerNetworkCallback(NetworkRequest.Builder().build(), cb)
        }
    }

    private fun unregisterNetworkWatcher() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        networkCallback?.let { cb ->
            runCatching { cm.unregisterNetworkCallback(cb) }
        }
        networkCallback = null
    }

    private fun onNetChanged() {
        ServerStateHolder.refreshAddresses(NetworkUtils.getLocalAddresses(applicationContext))
        val state = ServerStateHolder.state.value
        if (state.status == ServerStatus.RUNNING) {
            val text = if (state.displayUrl != null) {
                getString(R.string.notif_serving_active)
            } else {
                getString(R.string.notif_waiting_network)
            }
            updateNotification(text)
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.server_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.server_channel_desc)
                setShowBadge(false)
            }
            mgr.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(contentText: String) {
        val mgr = getSystemService(NotificationManager::class.java)
        mgr.notify(NOTIFICATION_ID, buildNotification(contentText))
    }

    private fun buildNotification(contentText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ServerService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_servy)
            .setColor(0xFF343A40.toInt())
            .setContentTitle(getString(R.string.notif_serving_title))
            .setContentText(contentText)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openIntent)
            .addAction(0, getString(R.string.notif_stop_action), stopIntent)
            .build()
    }
}
