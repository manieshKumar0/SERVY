package com.example.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppPreferences
import com.example.data.AppSettings
import com.example.data.SafFolderRef
import com.example.data.SharedEntryRef
import com.example.network.NetworkUtils
import com.example.server.DeviceHubRegistry
import com.example.ui.remote.RemoteClientController
import com.example.ui.remote.RemoteHubUiState
import com.example.service.ServerRuntimeState
import com.example.service.ServerService
import com.example.service.ServerStateHolder
import com.example.service.ServerStatus
import com.example.storage.EntryItem
import com.example.storage.MimeTypes
import com.example.storage.VirtualStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

enum class AppTab {
    HOME,
    FILES,
    ACTIVITY,
    SETTINGS,
}

enum class ActivityDetailSection {
    ALL,
    DEVICES,
    VIEWERS,
    TRANSFERS,
    HISTORY,
}

data class FolderSummary(
    val id: String,
    val name: String,
    val isQuickShare: Boolean,
    val isSingleFile: Boolean = false,
    val itemCount: Int?,
    val subtitle: String,
    val targetPath: String = "/",
)

data class FileBrowserUiState(
    val isOpen: Boolean = false,
    val currentPath: String = "/",
    val entries: List<EntryItem> = emptyList(),
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val canWrite: Boolean = false,
    val message: String? = null,
)

data class MainUiState(
    val settings: AppSettings = AppSettings(),
    val server: ServerRuntimeState = ServerRuntimeState(),
    val folders: List<FolderSummary> = emptyList(),
    val browser: FileBrowserUiState = FileBrowserUiState(),
    val selectedTab: AppTab = AppTab.HOME,
    val activityDetailSection: ActivityDetailSection? = null,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val prefs = AppPreferences(appContext)
    private val quickShareCountFlow = MutableStateFlow(0)
    private val browserState = MutableStateFlow(FileBrowserUiState())
    private val selectedTabFlow = MutableStateFlow(AppTab.HOME)
    private val activityDetailSectionFlow = MutableStateFlow<ActivityDetailSection?>(null)
    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    val remoteController = RemoteClientController(
        context = appContext,
        scope = viewModelScope,
        onMessage = { msg -> _snackbarEvents.tryEmit(msg) },
    )
    val remoteHubState: StateFlow<RemoteHubUiState> = remoteController.state

    @Volatile
    private var latestSettings = AppSettings()

    private val storage = VirtualStorage(
        contentResolver = appContext.contentResolver,
        mountsProvider = { VirtualStorage.buildMounts(appContext, latestSettings) },
        excludedPathsProvider = { latestSettings.excludedPaths },
    )

    val uiState: StateFlow<MainUiState> = combine(
        prefs.settingsFlow,
        ServerStateHolder.state,
        quickShareCountFlow,
        browserState,
        combine(selectedTabFlow, activityDetailSectionFlow) { tab, section -> tab to section },
    ) { settings, server, qsCount, browser, (selectedTab, activityDetailSection) ->
        latestSettings = settings
        val folders = buildHomeRecentSharedItems(settings = settings, quickShareCount = qsCount)
        MainUiState(
            settings = settings,
            server = server.copy(
                port = if (server.status == ServerStatus.RUNNING || settings.rotatePortOnStart) server.port else settings.port,
                encrypted = if (server.status == ServerStatus.RUNNING) server.encrypted else settings.encryptionEnabled,
                readOnlyMode = if (server.status == ServerStatus.RUNNING) server.readOnlyMode else settings.readOnlyMode,
                bandwidthCapMbps = if (server.status == ServerStatus.RUNNING) server.bandwidthCapMbps else settings.bandwidthCapMbps,
            ),
            folders = folders,
            browser = browser,
            selectedTab = selectedTab,
            activityDetailSection = activityDetailSection,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MainUiState(),
    )

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val s = prefs.ensurePasscodeInitialized()
            latestSettings = s
            val cur = ServerStateHolder.state.value
            if (cur.status != ServerStatus.RUNNING && s.rotatePortOnStart && (cur.port == 8443 || cur.port == 8080)) {
                val initialPort = NetworkUtils.findAvailableRandomPort(excludePort = cur.lastBoundPort)
                ServerStateHolder.update { it.copy(port = initialPort, readOnlyMode = s.readOnlyMode) }
            }
            loadOfflineHubTelemetry()
        }
        viewModelScope.launch {
            ServerStateHolder.userMessages.collect { msg ->
                _snackbarEvents.tryEmit(msg)
            }
        }
        refreshStatus(userTriggered = false)
    }

    override fun onCleared() {
        remoteController.onCleared()
        super.onCleared()
    }

    fun refreshStatus(userTriggered: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            ServerStateHolder.update { it.copy(isRefreshingNetwork = true) }
            try {
                if (userTriggered) delay(240)
                latestSettings = prefs.settingsFlow.first()
                val found = NetworkUtils.getLocalAddresses(appContext)
                ServerStateHolder.refreshAddresses(found)
                refreshBackgroundHealth()
                if (ServerStateHolder.state.value.status == ServerStatus.RUNNING) {
                    val intent = Intent(appContext, ServerService::class.java).apply {
                        action = ServerService.ACTION_REFRESH_NETWORK
                    }
                    runCatching { appContext.startService(intent) }
                }
                refreshQuickShareCount()
                if (browserState.value.isOpen || selectedTabFlow.value == AppTab.FILES) {
                    loadDirectoryInternal(browserState.value.currentPath, keepMessage = true)
                }
                if (userTriggered) {
                    val active = ServerStateHolder.state.value.activeAddress
                    val msg = if (active != null) {
                        "Refreshed · ${active.ip} (${found.size} ${if (found.size == 1) "interface" else "interfaces"})"
                    } else {
                        "No Wi-Fi or Hotspot address found"
                    }
                    _snackbarEvents.tryEmit(msg)
                }
            } finally {
                ServerStateHolder.update { it.copy(isRefreshingNetwork = false) }
            }
        }
    }

    fun refreshBackgroundHealth() {
        val ignoringBattery = runCatching {
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isIgnoringBatteryOptimizations(appContext.packageName) ?: true
        }.getOrDefault(true)
        val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        ServerStateHolder.updateBackgroundHealth(
            isIgnoringBatteryOptimizations = ignoringBattery,
            hasNotificationPermission = notifGranted,
        )
    }

    private fun refreshQuickShareCount() {
        val dir = VirtualStorage.defaultQuickShareDir(appContext)
        val count = dir.listFiles()?.count { !it.name.startsWith(".") } ?: 0
        quickShareCountFlow.value = count
    }

    suspend fun monitorNetworkWhileForeground() {
        val cm = runCatching {
            appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        }.getOrNull()
        val callback = if (cm != null) {
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    syncLocalAddressesQuietly()
                }

                override fun onLost(network: Network) {
                    syncLocalAddressesQuietly()
                }

                override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                    syncLocalAddressesQuietly()
                }
            }
        } else {
            null
        }
        if (cm != null && callback != null) {
            runCatching {
                cm.registerNetworkCallback(NetworkRequest.Builder().build(), callback)
            }
        }
        try {
            while (currentCoroutineContext().isActive) {
                withContext(Dispatchers.IO) {
                    syncLocalAddressesQuietly()
                    refreshBackgroundHealth()
                }
                delay(2_500)
            }
        } finally {
            if (cm != null && callback != null) {
                runCatching { cm.unregisterNetworkCallback(callback) }
            }
        }
    }

    private fun syncLocalAddressesQuietly() {
        val found = NetworkUtils.getLocalAddresses(appContext)
        if (found != ServerStateHolder.state.value.addresses) {
            ServerStateHolder.refreshAddresses(found)
        }
    }

    fun toggleServer() {
        val current = ServerStateHolder.state.value.status
        if (current == ServerStatus.RUNNING || current == ServerStatus.STARTING) {
            val stopIntent = Intent(appContext, ServerService::class.java).apply {
                action = ServerService.ACTION_STOP
            }
            appContext.startService(stopIntent)
        } else {
            viewModelScope.launch(Dispatchers.IO) {
                val found = NetworkUtils.getLocalAddresses(appContext)
                ServerStateHolder.refreshAddresses(found)
                if (found.isEmpty()) {
                    _snackbarEvents.tryEmit("Enable Wi-Fi or Hotspot before starting the server")
                    return@launch
                }
                val startIntent = Intent(appContext, ServerService::class.java).apply {
                    action = ServerService.ACTION_START
                }
                ContextCompat.startForegroundService(appContext, startIntent)
            }
        }
    }

    fun selectAddress(index: Int) {
        ServerStateHolder.selectAddress(index)
    }

    fun rotateQrToken() {
        if (ServerStateHolder.state.value.status != ServerStatus.RUNNING) return
        val intent = Intent(appContext, ServerService::class.java).apply {
            action = ServerService.ACTION_ROTATE_QR
        }
        runCatching { appContext.startService(intent) }
        _snackbarEvents.tryEmit("Generated new single-use QR token")
    }

    fun revokeSessions() {
        if (ServerStateHolder.state.value.status != ServerStatus.RUNNING) return
        val intent = Intent(appContext, ServerService::class.java).apply {
            action = ServerService.ACTION_REVOKE_SESSIONS
        }
        runCatching { appContext.startService(intent) }
        _snackbarEvents.tryEmit("Signed out all connected browsers")
    }

    fun shareFolderAtCurrentPath(treeUri: Uri) {
        val targetPath = VirtualStorage.normalizeVirtualPath(browserState.value.currentPath)
        shareFolderIntoPath(treeUri, targetPath, refreshBrowser = true)
    }

    private fun shareFolderIntoPath(treeUri: Uri, parentPath: String, refreshBrowser: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            takePersistableTreePermission(treeUri)
            latestSettings = prefs.settingsFlow.first()
            val existingNames = storage.listDirectory(parentPath).getOrDefault(emptyList()).map { it.name }.toSet()
            val rawName = resolveTreeDisplayName(treeUri)
            val finalName = uniqueDisplayName(rawName, existingNames)
            prefs.addSharedEntry(
                SharedEntryRef(
                    id = UUID.randomUUID().toString().take(8),
                    parentPath = VirtualStorage.normalizeVirtualPath(parentPath),
                    name = finalName,
                    uriString = treeUri.toString(),
                    isDirectory = true,
                )
            )
            latestSettings = prefs.settingsFlow.first()
            restartIfRunning()
            if (refreshBrowser) {
                loadDirectoryInternal(parentPath, overrideMessage = "Shared folder \"$finalName\"")
            }
        }
    }

    fun shareFilesAtCurrentPath(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            latestSettings = prefs.settingsFlow.first()
            val targetDir = VirtualStorage.normalizeVirtualPath(browserState.value.currentPath)
            browserState.update { it.copy(isLoading = true) }

            val existingNames = storage.listDirectory(targetDir).getOrDefault(emptyList())
                .map { it.name }
                .toMutableSet()
            var sharedCount = 0
            var lastError: String? = null

            for (uri in uris) {
                val rawName = resolveUriDisplayName(uri)
                val persisted = takePersistableReadPermission(uri)
                if (persisted) {
                    val finalName = uniqueDisplayName(rawName, existingNames)
                    existingNames.add(finalName)
                    val (size, mime) = resolveUriSizeAndMime(uri, finalName)
                    prefs.addSharedEntry(
                        SharedEntryRef(
                            id = UUID.randomUUID().toString().take(8),
                            parentPath = targetDir,
                            name = finalName,
                            uriString = uri.toString(),
                            isDirectory = false,
                            size = size,
                            mimeType = mime,
                        )
                    )
                    sharedCount++
                } else {
                    runCatching {
                        if (!canWritePath(targetDir)) {
                            error("File provider did not allow persistent sharing")
                        }
                        appContext.contentResolver.openInputStream(uri)?.use { input ->
                            storage.saveUploadedFile(targetDir, rawName, input).getOrThrow()
                        } ?: error("Unable to read selected file")
                    }.onSuccess {
                        sharedCount++
                    }.onFailure { err ->
                        lastError = err.message
                    }
                }
            }

            latestSettings = prefs.settingsFlow.first()
            refreshQuickShareCount()
            if (sharedCount > 0) restartIfRunning()
            val msg = when {
                sharedCount > 0 && lastError == null ->
                    if (sharedCount == 1) "Shared 1 file" else "Shared $sharedCount files"
                sharedCount > 0 -> "Shared $sharedCount files (${lastError ?: "some skipped"})"
                else -> lastError ?: "Unable to share selected file"
            }
            loadDirectoryInternal(targetDir, overrideMessage = msg)
        }
    }

    fun removeSafFolder(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            prefs.removeSafFolder(id)
            latestSettings = prefs.settingsFlow.first()
            restartIfRunning()
            if (browserState.value.isOpen || selectedTabFlow.value == AppTab.FILES) {
                loadDirectoryInternal(browserState.value.currentPath, keepMessage = true)
            }
        }
    }

    fun setIncludeQuickShare(include: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            prefs.setIncludeQuickShare(include)
            latestSettings = prefs.settingsFlow.first()
            restartIfRunning()
            if (browserState.value.isOpen || selectedTabFlow.value == AppTab.FILES) {
                loadDirectoryInternal(browserState.value.currentPath, keepMessage = true)
            }
        }
    }

    fun setReadOnlyMode(readOnly: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            prefs.setReadOnlyMode(readOnly)
            latestSettings = prefs.settingsFlow.first()
            restartIfRunning()
        }
    }

    fun setEncryptionEnabled(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            prefs.setEncryptionEnabled(enabled)
            latestSettings = prefs.settingsFlow.first()
            val cur = ServerStateHolder.state.value
            if (cur.status != ServerStatus.RUNNING) {
                ServerStateHolder.update { it.copy(encrypted = enabled) }
            } else {
                restartIfRunning()
            }
            _snackbarEvents.tryEmit(
                if (enabled) "HTTPS encryption enabled" else "Wire-Speed HTTP enabled (private hotspot only)"
            )
        }
    }

    fun setBandwidthCapMbps(mbps: Int) {
        val clamped = mbps.coerceIn(0, 500)
        ServerStateHolder.update { it.copy(bandwidthCapMbps = clamped) }
        viewModelScope.launch(Dispatchers.IO) {
            prefs.setBandwidthCapMbps(clamped)
            latestSettings = prefs.settingsFlow.first()
            if (ServerStateHolder.state.value.status == ServerStatus.RUNNING) {
                val intent = Intent(appContext, ServerService::class.java).apply {
                    action = ServerService.ACTION_SET_BANDWIDTH_CAP
                    putExtra(ServerService.EXTRA_BANDWIDTH_CAP_MBPS, clamped)
                }
                runCatching { appContext.startService(intent) }
            }
        }
    }

    fun updateSettings(
        port: Int,
        rotatePortOnStart: Boolean,
        encrypted: Boolean,
        passcodeEnabled: Boolean,
        passcode: String,
        includeQuickShare: Boolean = latestSettings.includeQuickShare,
        readOnlyMode: Boolean = latestSettings.readOnlyMode,
        bandwidthCapMbps: Int = latestSettings.bandwidthCapMbps,
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val clampedCap = bandwidthCapMbps.coerceIn(0, 500)
            prefs.setPort(port)
            prefs.setRotatePortOnStart(rotatePortOnStart)
            prefs.setEncryptionEnabled(encrypted)
            prefs.setPasscodeConfig(passcodeEnabled, passcode)
            prefs.setIncludeQuickShare(includeQuickShare)
            prefs.setReadOnlyMode(readOnlyMode)
            prefs.setBandwidthCapMbps(clampedCap)
            latestSettings = prefs.settingsFlow.first()
            val cur = ServerStateHolder.state.value
            if (cur.status != ServerStatus.RUNNING) {
                val nextPort = if (rotatePortOnStart) {
                    NetworkUtils.findAvailableRandomPort(excludePort = cur.lastBoundPort)
                } else {
                    port
                }
                ServerStateHolder.update {
                    it.copy(port = nextPort, readOnlyMode = readOnlyMode, bandwidthCapMbps = clampedCap)
                }
            } else {
                val intent = Intent(appContext, ServerService::class.java).apply {
                    action = ServerService.ACTION_SET_BANDWIDTH_CAP
                    putExtra(ServerService.EXTRA_BANDWIDTH_CAP_MBPS, clampedCap)
                }
                runCatching { appContext.startService(intent) }
            }
            restartIfRunning()
        }
    }

    fun setThemeMode(mode: String) {
        viewModelScope.launch {
            prefs.setThemeMode(mode)
            latestSettings = prefs.settingsFlow.first()
        }
    }

    fun selectTab(tab: AppTab) {
        selectedTabFlow.value = tab
        activityDetailSectionFlow.value = null
        if (tab == AppTab.FILES) {
            viewModelScope.launch(Dispatchers.IO) {
                latestSettings = prefs.settingsFlow.first()
                loadDirectoryInternal(browserState.value.currentPath, keepMessage = false)
            }
        } else if (tab == AppTab.ACTIVITY) {
            viewModelScope.launch(Dispatchers.IO) {
                latestSettings = prefs.settingsFlow.first()
                loadOfflineHubTelemetry()
            }
        }
    }

    fun openActivityDetail(section: ActivityDetailSection) {
        selectedTabFlow.value = AppTab.ACTIVITY
        activityDetailSectionFlow.value = section
    }

    fun closeActivityDetail() {
        activityDetailSectionFlow.value = null
    }

    fun clearActivities() {
        ServerStateHolder.clearActivities()
        if (ServerStateHolder.state.value.status == ServerStatus.RUNNING) {
            val intent = Intent(appContext, ServerService::class.java).apply {
                action = ServerService.ACTION_CLEAR_HISTORY
            }
            runCatching { appContext.startService(intent) }
        } else {
            viewModelScope.launch(Dispatchers.IO) {
                loadOfflineHubTelemetry(clearHistory = true)
            }
        }
    }

    fun sendFilesToDevice(deviceId: String, targetPath: String, uris: List<Uri>) {
        if (deviceId.isBlank() || targetPath.isBlank() || uris.isEmpty()) return
        if (ServerStateHolder.state.value.status != ServerStatus.RUNNING) {
            _snackbarEvents.tryEmit("Start the server before sending files")
            return
        }
        val intent = Intent(appContext, ServerService::class.java).apply {
            action = ServerService.ACTION_SEND_TO_DEVICE
            putExtra(ServerService.EXTRA_DEVICE_ID, deviceId)
            putExtra(ServerService.EXTRA_TARGET_PATH, targetPath)
            putParcelableArrayListExtra(ServerService.EXTRA_URIS, ArrayList(uris))
        }
        val started = runCatching { appContext.startService(intent) }.isSuccess
        if (started) {
            val noun = if (uris.size == 1) "file" else "files"
            _snackbarEvents.tryEmit("Sending ${uris.size} $noun...")
        } else {
            _snackbarEvents.tryEmit("Unable to start transfer service")
        }
    }

    private fun loadOfflineHubTelemetry(clearHistory: Boolean = false) {
        if (ServerStateHolder.state.value.status == ServerStatus.RUNNING) return
        val phoneName = Build.MODEL?.takeIf { it.isNotBlank() } ?: "This Phone"
        val reg = DeviceHubRegistry(
            persistFile = File(appContext.filesDir, "servy_devices.json"),
            phoneNameProvider = { phoneName },
        )
        if (clearHistory) {
            reg.clearActivityHistory()
        }
        val snap = reg.buildTelemetrySnapshot()
        val configuredRoots = VirtualStorage.buildMounts(appContext, latestSettings).map { it.name }.distinct()
        val adjustedDevices = snap.devices.map { d ->
            if (d.id == DeviceHubRegistry.PHONE_DEVICE_ID && d.lastRoots.isEmpty() && configuredRoots.isNotEmpty()) {
                d.copy(lastRoots = configuredRoots)
            } else {
                d
            }
        }
        val customTotal = (adjustedDevices.size - 1).coerceAtLeast(0)
        ServerStateHolder.update {
            it.copy(
                registeredDevicesCount = customTotal,
                hubTelemetry = snap.copy(devices = adjustedDevices),
            )
        }
    }

    fun openFileBrowser(folder: FolderSummary? = null) {
        selectedTabFlow.value = AppTab.FILES
        viewModelScope.launch(Dispatchers.IO) {
            latestSettings = prefs.settingsFlow.first()
            val mounts = VirtualStorage.buildMounts(appContext, latestSettings)
            val targetPath = when {
                folder == null -> "/"
                folder.isSingleFile -> folder.targetPath
                mounts.size == 1 && !mounts.first().isSingleFile &&
                    VirtualStorage.normalizeVirtualPath(mounts.first().parentPath) == "/" -> "/"
                else -> folder.targetPath
            }
            browserState.update { it.copy(isOpen = true, isLoading = true, message = null) }
            loadDirectoryInternal(targetPath)
        }
    }

    fun openBrowserPath(virtualPath: String) {
        viewModelScope.launch(Dispatchers.IO) {
            browserState.update { it.copy(isLoading = true, message = null) }
            loadDirectoryInternal(virtualPath)
        }
    }

    fun navigateBrowserBack() {
        val current = browserState.value.currentPath
        val segments = runCatching { VirtualStorage.parseSegments(current) }.getOrDefault(emptyList())
        if (segments.isEmpty()) {
            selectedTabFlow.value = AppTab.HOME
            closeFileBrowser()
        } else {
            val parent = if (segments.size <= 1) "/" else "/" + segments.dropLast(1).joinToString("/")
            openBrowserPath(parent)
        }
    }

    fun closeFileBrowser() {
        selectedTabFlow.value = AppTab.HOME
        browserState.update {
            it.copy(isOpen = false, message = null)
        }
    }

    fun refreshFileBrowser() {
        if (browserState.value.isRefreshing) return
        viewModelScope.launch(Dispatchers.IO) {
            browserState.update { it.copy(isRefreshing = true) }
            try {
                delay(240)
                latestSettings = prefs.settingsFlow.first()
                refreshQuickShareCount()
                loadDirectoryInternal(browserState.value.currentPath, keepMessage = false)
            } finally {
                browserState.update { it.copy(isRefreshing = false) }
            }
        }
    }

    fun unshareItemInBrowser(item: EntryItem) {
        viewModelScope.launch(Dispatchers.IO) {
            latestSettings = prefs.settingsFlow.first()
            val itemPath = VirtualStorage.normalizeVirtualPath(item.path)

            val sharedMatch = latestSettings.sharedEntries.firstOrNull { ref ->
                val full = VirtualStorage.normalizeVirtualPath(
                    if (ref.parentPath == "/") "/${ref.name}" else "${ref.parentPath}/${ref.name}"
                )
                full == itemPath
            }
            val legacySafMatch = latestSettings.safFolders.firstOrNull { ref ->
                "/${ref.name}" == itemPath
            }

            when {
                sharedMatch != null -> prefs.removeSharedEntry(sharedMatch.id)
                legacySafMatch != null -> prefs.removeSafFolder(legacySafMatch.id)
                itemPath == "/Quick Share" && latestSettings.includeQuickShare -> prefs.setIncludeQuickShare(false)
                else -> prefs.addExcludedPath(itemPath)
            }

            latestSettings = prefs.settingsFlow.first()
            restartIfRunning()
            loadDirectoryInternal(
                browserState.value.currentPath,
                overrideMessage = "Removed \"${item.name}\" from sharing (kept on device)",
            )
        }
    }

    fun clearBrowserMessage() {
        browserState.update { it.copy(message = null) }
    }

    private fun loadDirectoryInternal(
        virtualPath: String,
        keepMessage: Boolean = false,
        overrideMessage: String? = null,
    ) {
        val mounts = VirtualStorage.buildMounts(appContext, latestSettings)
        val normalized = normalizePath(virtualPath)
        val result = storage.listDirectory(normalized)
        result.onSuccess { items ->
            browserState.update { prev ->
                prev.copy(
                    isOpen = true,
                    currentPath = normalized,
                    entries = items,
                    isLoading = false,
                    isRefreshing = false,
                    canWrite = canWritePath(normalized, mounts),
                    message = overrideMessage ?: if (keepMessage) prev.message else null,
                )
            }
        }.onFailure { err ->
            if (normalized != "/") {
                val rootResult = storage.listDirectory("/")
                browserState.update { prev ->
                    prev.copy(
                        isOpen = true,
                        currentPath = "/",
                        entries = rootResult.getOrDefault(emptyList()),
                        isLoading = false,
                        isRefreshing = false,
                        canWrite = canWritePath("/", mounts),
                        message = overrideMessage ?: err.message ?: "Folder not found",
                    )
                }
            } else {
                browserState.update { prev ->
                    prev.copy(
                        isOpen = true,
                        isLoading = false,
                        isRefreshing = false,
                        entries = emptyList(),
                        message = overrideMessage ?: err.message ?: "Unable to read folder",
                    )
                }
            }
        }
    }

    private fun canWritePath(
        virtualPath: String,
        mounts: List<com.example.storage.StorageMount> = VirtualStorage.buildMounts(appContext, latestSettings),
    ): Boolean {
        if (mounts.isEmpty()) return false
        if (mounts.size == 1 && !mounts.first().isSingleFile && VirtualStorage.normalizeVirtualPath(mounts.first().parentPath) == "/") {
            return true
        }
        return VirtualStorage.parseSegments(virtualPath).isNotEmpty()
    }

    private fun normalizePath(virtualPath: String): String = VirtualStorage.normalizeVirtualPath(virtualPath)

    private fun restartIfRunning() {
        if (ServerStateHolder.state.value.status == ServerStatus.RUNNING) {
            val intent = Intent(appContext, ServerService::class.java).apply {
                action = ServerService.ACTION_RESTART
            }
            ContextCompat.startForegroundService(appContext, intent)
        }
    }

    private fun takePersistableTreePermission(treeUri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(treeUri, flags)
        }.onFailure {
            runCatching {
                appContext.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
    }

    private fun takePersistableReadPermission(uri: Uri): Boolean {
        return runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
            true
        }.getOrElse {
            appContext.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
        }
    }

    private fun resolveTreeDisplayName(treeUri: Uri): String {
        return runCatching {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            appContext.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            } ?: docId.substringAfter(':').substringAfterLast('/').ifBlank { "Shared Folder" }
        }.getOrDefault("Shared Folder")
    }

    private fun resolveUriDisplayName(uri: Uri): String {
        runCatching {
            appContext.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "file" } ?: "file"
    }

    private fun resolveUriSizeAndMime(uri: Uri, fileName: String): Pair<Long, String> {
        var size = 0L
        runCatching {
            appContext.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !cursor.isNull(idx)) size = cursor.getLong(idx)
                }
            }
        }
        if (size <= 0L) {
            runCatching {
                appContext.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    if (pfd.statSize > 0L) size = pfd.statSize
                }
            }
        }
        val providerMime = runCatching { appContext.contentResolver.getType(uri) }.getOrNull()
        val mime = if (!providerMime.isNullOrBlank() && providerMime != "application/octet-stream") {
            providerMime
        } else {
            MimeTypes.fromFileName(fileName)
        }
        return size.coerceAtLeast(0L) to mime
    }

    private fun uniqueDisplayName(name: String, existing: Set<String>): String {
        if (name !in existing) return name
        val dotIdx = name.lastIndexOf('.')
        val base = if (dotIdx > 0) name.substring(0, dotIdx) else name
        val ext = if (dotIdx > 0) name.substring(dotIdx) else ""
        var counter = 1
        var candidate = "$base ($counter)$ext"
        while (candidate in existing) {
            counter++
            candidate = "$base ($counter)$ext"
        }
        return candidate
    }
}

internal fun buildHomeRecentSharedItems(
    settings: AppSettings,
    quickShareCount: Int,
): List<FolderSummary> = buildList {
    val recentCustom = buildList {
        settings.safFolders.forEach { ref ->
            add(
                FolderSummary(
                    id = ref.id,
                    name = ref.name,
                    isQuickShare = false,
                    itemCount = null,
                    subtitle = "Phone folder",
                    targetPath = "/${ref.name}",
                )
            )
        }
        settings.sharedEntries.forEach { ref ->
            val loc = VirtualStorage.normalizeVirtualPath(ref.parentPath)
            add(
                FolderSummary(
                    id = ref.id,
                    name = ref.name,
                    isQuickShare = false,
                    isSingleFile = !ref.isDirectory,
                    itemCount = null,
                    subtitle = if (ref.isDirectory) {
                        if (loc == "/") "Phone folder" else "Folder in $loc"
                    } else {
                        if (loc == "/") "Shared file" else "File in $loc"
                    },
                    targetPath = if (ref.isDirectory) {
                        if (loc == "/") "/${ref.name}" else "$loc/${ref.name}"
                    } else {
                        loc
                    },
                )
            )
        }
    }
    addAll(recentCustom.asReversed().take(5))
    if (settings.includeQuickShare) {
        add(
            FolderSummary(
                id = "quick_share",
                name = "Quick Share",
                isQuickShare = true,
                itemCount = quickShareCount,
                subtitle = "Built-in workspace",
                targetPath = "/Quick Share",
            )
        )
    }
}
