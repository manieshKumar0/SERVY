package com.example.ui.remote

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.network.DiscoveredServyPeer
import com.example.network.NetworkUtils
import com.example.network.NsdPeerParser
import com.example.network.PeerTlsVerifier
import com.example.network.RemoteDeviceTab
import com.example.network.RemoteFileEntry
import com.example.network.RemotePlaybackProgress
import com.example.network.SavedPeerBookmark
import com.example.network.SavedPeerStore
import com.example.network.ServyNsdDiscovery
import com.example.network.ServyRemoteClient
import com.example.server.DeviceHubRegistry
import com.example.service.ServerStateHolder
import com.example.service.ServerStatus
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Coordinates LAN mDNS discovery, TLS fingerprint verification (TOFU), PIN/QR authentication,
 * remote directory browsing, file transfers, and native Media3 playback against another Servy hub.
 */
class RemoteClientController(
    context: Context,
    private val scope: CoroutineScope,
    private val onMessage: (String) -> Unit,
) {
    private val appContext = context.applicationContext

    private val discovery = ServyNsdDiscovery(appContext) {
        val srv = ServerStateHolder.state.value
        val runningPort = if (srv.status == ServerStatus.RUNNING) srv.port else null
        val localIps = (srv.addresses.map { it.ip } + NetworkUtils.getLocalAddresses(appContext).map { it.ip }).toSet()
        ServyNsdDiscovery.SelfFilterInfo(
            localInstanceId = srv.localNsdInstanceId,
            localRunningPort = runningPort,
            localIps = localIps,
        )
    }

    private val savedPeerStore = SavedPeerStore(File(appContext.filesDir, "servy_saved_peers.json"))

    private val _state = MutableStateFlow(RemoteHubUiState(savedPeers = savedPeerStore.list()))
    val state: StateFlow<RemoteHubUiState> = _state.asStateFlow()

    @Volatile
    private var activeClient: ServyRemoteClient? = null

    @Volatile
    private var pendingQrToken: String? = null

    private val trustedFingerprints = HashMap<String, String>()
    @Volatile
    private var transferPaused = false
    private var transferJob: Job? = null
    private var browseJob: Job? = null

    init {
        for (peer in savedPeerStore.list()) {
            val fp = peer.pinnedFingerprintHex
            if (peer.encrypted && !fp.isNullOrBlank()) {
                trustedFingerprints["${peer.host.lowercase(Locale.US)}:${peer.port}"] = fp
            }
        }

        discovery.peers
            .onEach { peers ->
                _state.update { it.copy(discoveredPeers = peers) }
            }
            .launchIn(scope)

        discovery.isScanning
            .onEach { scanning ->
                _state.update { it.copy(isScanning = scanning) }
            }
            .launchIn(scope)

        discovery.scanError
            .onEach { err ->
                _state.update { it.copy(scanError = err) }
            }
            .launchIn(scope)
    }

    fun openNearbyHub() {
        _state.update { it.copy(isOpen = true, connectError = null, savedPeers = savedPeerStore.list()) }
        if (activeClient == null) {
            discovery.startDiscovery()
        }
    }

    fun closeNearbyHub() {
        cancelActiveTransfer()
        releaseActivePlayer()
        disconnectSession(keepOpen = false)
        discovery.stopDiscovery()
        _state.update {
            RemoteHubUiState(
                isOpen = false,
                discoveredPeers = emptyList(),
                savedPeers = savedPeerStore.list(),
            )
        }
    }

    fun refreshDiscovery() {
        discovery.reevaluateSelfFilter()
        discovery.startDiscovery()
    }

    fun pauseDiscovery() {
        discovery.stopDiscovery()
    }

    fun resumeDiscoveryIfNeeded() {
        if (_state.value.isOpen && activeClient == null) {
            discovery.startDiscovery()
        }
    }

    fun connectToDiscoveredPeer(peer: DiscoveredServyPeer) {
        beginConnection(
            displayName = peer.displayName,
            host = peer.host,
            port = peer.port,
            encrypted = peer.encrypted,
            advertisedFingerprintHex = peer.advertisedFingerprintHex,
            qrToken = null,
        )
    }

    fun connectToSavedPeer(bookmark: SavedPeerBookmark) {
        beginConnection(
            displayName = bookmark.displayName,
            host = bookmark.host,
            port = bookmark.port,
            encrypted = bookmark.encrypted,
            advertisedFingerprintHex = bookmark.pinnedFingerprintHex,
            qrToken = null,
        )
    }

    fun renameSavedPeer(id: String, newName: String) {
        val updated = savedPeerStore.rename(id, newName)
        if (updated != null) {
            _state.update { cur ->
                val connectedMatch = cur.connectedUrl == updated.baseUrl
                cur.copy(
                    savedPeers = savedPeerStore.list(),
                    connectedTitle = if (connectedMatch) updated.displayName else cur.connectedTitle,
                )
            }
            onMessage("Renamed to \"${updated.displayName}\"")
        }
    }

    fun removeSavedPeer(id: String) {
        val removed = savedPeerStore.remove(id)
        if (removed != null) {
            trustedFingerprints.remove("${removed.host.lowercase(Locale.US)}:${removed.port}")
            _state.update { it.copy(savedPeers = savedPeerStore.list()) }
            onMessage("Removed \"${removed.displayName}\"")
        }
    }

    fun connectManually(rawAddress: String) {
        val parsed = NsdPeerParser.parseManualConnectInput(rawAddress, defaultHttps = true)
        parsed.onFailure { err ->
            _state.update { it.copy(connectError = err.message ?: "Invalid server address") }
        }.onSuccess { target ->
            beginConnection(
                displayName = "${target.host}:${target.port}",
                host = target.host,
                port = target.port,
                encrypted = target.scheme == "https",
                advertisedFingerprintHex = null,
                qrToken = target.qrToken,
            )
        }
    }

    private fun beginConnection(
        displayName: String,
        host: String,
        port: Int,
        encrypted: Boolean,
        advertisedFingerprintHex: String?,
        qrToken: String?,
    ) {
        _state.update { it.copy(isConnecting = true, connectError = null, tlsPrompt = null, pinPrompt = null) }
        pendingQrToken = qrToken

        if (!encrypted) {
            establishClientSession(
                displayName = displayName,
                host = host,
                port = port,
                encrypted = false,
                pinnedFingerprintHex = null,
                qrToken = qrToken,
            )
            return
        }

        val key = "${host.lowercase(Locale.US)}:$port"
        val preApproved = trustedFingerprints[key]
        scope.launch(Dispatchers.IO) {
            val probeRes = PeerTlsVerifier.probePeerCertificate(
                host = host,
                port = port,
                advertisedFingerprintHex = advertisedFingerprintHex,
            )
            probeRes.onFailure { err ->
                _state.update {
                    it.copy(
                        isConnecting = false,
                        connectError = err.message ?: "Unable to connect to $host:$port",
                    )
                }
            }.onSuccess { probe ->
                val matchesPreApproved = preApproved != null && preApproved == probe.sha256Hex
                if (matchesPreApproved) {
                    establishClientSession(
                        displayName = displayName,
                        host = host,
                        port = port,
                        encrypted = true,
                        pinnedFingerprintHex = probe.sha256Hex,
                        qrToken = qrToken,
                    )
                } else {
                    _state.update {
                        it.copy(
                            isConnecting = false,
                            tlsPrompt = TlsVerificationPrompt(
                                host = host,
                                port = port,
                                displayName = displayName,
                                probe = probe,
                                qrToken = qrToken,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun acceptTlsPrompt() {
        val prompt = _state.value.tlsPrompt ?: return
        val key = "${prompt.host.lowercase(Locale.US)}:${prompt.port}"
        trustedFingerprints[key] = prompt.probe.sha256Hex
        _state.update { it.copy(tlsPrompt = null, isConnecting = true, connectError = null) }
        establishClientSession(
            displayName = prompt.displayName,
            host = prompt.host,
            port = prompt.port,
            encrypted = true,
            pinnedFingerprintHex = prompt.probe.sha256Hex,
            qrToken = prompt.qrToken,
        )
    }

    fun dismissTlsPrompt() {
        pendingQrToken = null
        _state.update { it.copy(tlsPrompt = null, isConnecting = false) }
    }

    private fun establishClientSession(
        displayName: String,
        host: String,
        port: Int,
        encrypted: Boolean,
        pinnedFingerprintHex: String?,
        qrToken: String?,
    ) {
        scope.launch(Dispatchers.IO) {
            runCatching { activeClient?.close() }
            val client = ServyRemoteClient(
                host = host,
                port = port,
                encrypted = encrypted,
                pinnedFingerprintHex = pinnedFingerprintHex,
            )
            activeClient = client

            val infoRes = client.fetchInfo()
            val info = infoRes.getOrElse { err ->
                client.close()
                if (activeClient === client) activeClient = null
                _state.update {
                    it.copy(
                        isConnecting = false,
                        connectError = err.message ?: "Failed to reach Servy peer",
                    )
                }
                return@launch
            }

            if (info.authRequired && !info.authenticated) {
                if (!qrToken.isNullOrBlank()) {
                    val authRes = client.authenticate(qrToken = qrToken)
                    if (authRes.isSuccess) {
                        onAuthenticatedSuccess(client, displayName, pinnedFingerprintHex)
                        return@launch
                    } else {
                        _state.update {
                            it.copy(
                                isConnecting = false,
                                pinPrompt = PinAuthPrompt(
                                    displayName = displayName,
                                    host = host,
                                    port = port,
                                    errorMessage = authRes.exceptionOrNull()?.message ?: "QR token expired; enter PIN",
                                ),
                            )
                        }
                        return@launch
                    }
                }
                _state.update {
                    it.copy(
                        isConnecting = false,
                        pinPrompt = PinAuthPrompt(
                            displayName = displayName,
                            host = host,
                            port = port,
                        ),
                    )
                }
                return@launch
            }

            if (!info.authRequired && !info.authenticated) {
                client.authenticate()
            }
            onAuthenticatedSuccess(client, displayName, pinnedFingerprintHex)
        }
    }

    fun submitPin(pin: String) {
        val prompt = _state.value.pinPrompt ?: return
        val client = activeClient ?: return
        _state.update {
            it.copy(pinPrompt = prompt.copy(isSubmitting = true, errorMessage = null))
        }
        scope.launch(Dispatchers.IO) {
            val res = client.authenticate(pin = pin)
            res.onFailure { err ->
                _state.update {
                    it.copy(
                        pinPrompt = prompt.copy(
                            isSubmitting = false,
                            errorMessage = err.message ?: "Invalid PIN",
                        ),
                    )
                }
            }.onSuccess {
                onAuthenticatedSuccess(
                    client = client,
                    displayName = prompt.displayName,
                    pinnedFingerprintHex = client.pinnedFingerprintHex,
                )
            }
        }
    }

    fun dismissPinPrompt() {
        val cur = activeClient
        activeClient = null
        scope.launch(Dispatchers.IO) { runCatching { cur?.close() } }
        _state.update { it.copy(pinPrompt = null, isConnecting = false) }
    }

    private suspend fun onAuthenticatedSuccess(
        client: ServyRemoteClient,
        displayName: String,
        pinnedFingerprintHex: String?,
    ) {
        val freshInfo = client.fetchInfo().getOrNull()
        val devices = client.fetchDevices().getOrDefault(
            listOf(
                RemoteDeviceTab(
                    id = DeviceHubRegistry.PHONE_DEVICE_ID,
                    name = displayName,
                    kind = "phone",
                    online = true,
                    readOnly = freshInfo?.readOnly ?: true,
                    roots = emptyList(),
                    writableRoots = emptyList(),
                )
            )
        )
        val initialDeviceId = devices.firstOrNull { it.online }?.id ?: DeviceHubRegistry.PHONE_DEVICE_ID
        val fpFormatted = pinnedFingerprintHex?.let { NsdPeerParser.formatFingerprintColon(it) }

        val savedRecord = savedPeerStore.upsert(
            displayName = displayName,
            host = client.host,
            port = client.port,
            encrypted = client.encrypted,
            pinnedFingerprintHex = pinnedFingerprintHex,
            readOnly = freshInfo?.readOnly ?: true,
            pinRequired = freshInfo?.authRequired ?: false,
        )
        if (client.encrypted && !pinnedFingerprintHex.isNullOrBlank()) {
            trustedFingerprints["${client.host.lowercase(Locale.US)}:${client.port}"] = pinnedFingerprintHex
        }

        discovery.stopDiscovery()
        _state.update {
            it.copy(
                isConnecting = false,
                connectError = null,
                tlsPrompt = null,
                pinPrompt = null,
                savedPeers = savedPeerStore.list(),
                connectedTitle = savedRecord.displayName,
                connectedUrl = client.baseUrl,
                connectedEncrypted = client.encrypted,
                connectedFingerprintFormatted = fpFormatted,
                serverInfo = freshInfo,
                devices = devices,
                selectedDeviceId = initialDeviceId,
                currentPath = "/",
                filterKind = "ALL",
                searchQuery = "",
                entries = emptyList(),
                canWrite = false,
                filesError = null,
            )
        }
        loadRemoteDirectory(deviceId = initialDeviceId, path = "/", refresh = true)
        refreshContinueWatching()
    }

    fun disconnectSession(keepOpen: Boolean = true) {
        cancelActiveTransfer()
        releaseActivePlayer()
        val old = activeClient
        activeClient = null
        if (old != null) {
            scope.launch(Dispatchers.IO) {
                runCatching { old.logout() }
                runCatching { old.close() }
            }
        }
        _state.update {
            it.copy(
                isOpen = keepOpen,
                connectedTitle = null,
                connectedUrl = null,
                connectedEncrypted = false,
                connectedFingerprintFormatted = null,
                serverInfo = null,
                devices = emptyList(),
                selectedDeviceId = DeviceHubRegistry.PHONE_DEVICE_ID,
                currentPath = "/",
                entries = emptyList(),
                canWrite = false,
                filesError = null,
                continueWatching = emptyList(),
                activeTransfer = null,
                activePlayer = null,
            )
        }
        if (keepOpen) {
            discovery.startDiscovery()
        }
    }

    fun selectRemoteDevice(deviceId: String) {
        loadRemoteDirectory(deviceId = deviceId, path = "/", refresh = false)
        refreshContinueWatching(deviceId)
    }

    fun openRemotePath(path: String) {
        loadRemoteDirectory(deviceId = _state.value.selectedDeviceId, path = path, refresh = false)
    }

    fun setFilterKind(kind: String) {
        _state.update { it.copy(filterKind = kind) }
        loadRemoteDirectory(
            deviceId = _state.value.selectedDeviceId,
            path = _state.value.currentPath,
            refresh = false,
        )
    }

    fun setSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
        loadRemoteDirectory(
            deviceId = _state.value.selectedDeviceId,
            path = _state.value.currentPath,
            refresh = false,
        )
    }

    fun refreshRemoteDirectory() {
        val client = activeClient ?: return
        scope.launch(Dispatchers.IO) {
            val devicesRes = client.fetchDevices()
            if (devicesRes.isSuccess) {
                _state.update { it.copy(devices = devicesRes.getOrThrow()) }
            }
        }
        loadRemoteDirectory(
            deviceId = _state.value.selectedDeviceId,
            path = _state.value.currentPath,
            refresh = true,
        )
        refreshContinueWatching()
    }

    fun navigateRemoteUpOrBack(): Boolean {
        if (_state.value.activePlayer != null) {
            releaseActivePlayer()
            return true
        }
        val cur = _state.value.currentPath
        if (_state.value.connectedUrl != null) {
            val trimmed = cur.trim('/')
            if (trimmed.isNotEmpty()) {
                val parent = "/" + trimmed.split('/').dropLast(1).joinToString("/")
                openRemotePath(parent)
                return true
            }
            disconnectSession(keepOpen = true)
            return true
        }
        closeNearbyHub()
        return true
    }

    private fun loadRemoteDirectory(
        deviceId: String,
        path: String,
        refresh: Boolean,
    ) {
        val client = activeClient ?: return
        val curKind = _state.value.filterKind
        val curQuery = _state.value.searchQuery
        browseJob?.cancel()
        _state.update {
            it.copy(
                selectedDeviceId = deviceId,
                isLoadingFiles = true,
                filesError = null,
            )
        }
        browseJob = scope.launch(Dispatchers.IO) {
            val res = client.listFiles(
                deviceId = deviceId,
                path = path,
                kind = curKind,
                query = curQuery,
                refresh = refresh,
            )
            res.onFailure { err ->
                _state.update {
                    it.copy(
                        isLoadingFiles = false,
                        filesError = err.message ?: "Unable to load folder",
                    )
                }
            }.onSuccess { listing ->
                _state.update {
                    it.copy(
                        selectedDeviceId = deviceId,
                        currentPath = listing.path,
                        entries = listing.entries,
                        canWrite = listing.canWrite,
                        isLoadingFiles = false,
                        filesError = null,
                    )
                }
            }
        }
    }

    private fun refreshContinueWatching(deviceIdOverride: String? = null) {
        val client = activeClient ?: return
        val devId = deviceIdOverride ?: _state.value.selectedDeviceId
        scope.launch(Dispatchers.IO) {
            val list = client.fetchPlaybackProgressList(deviceId = devId).getOrDefault(emptyList())
            _state.update { it.copy(continueWatching = list.filter { item -> item.positionSec >= 5.0 }) }
        }
    }

    fun downloadRemoteFileToUri(entry: RemoteFileEntry, destinationUri: Uri) {
        val client = activeClient ?: return
        val deviceId = _state.value.selectedDeviceId
        cancelActiveTransfer()
        transferJob = scope.launch(Dispatchers.IO) {
            _state.update {
                it.copy(
                    activeTransfer = RemoteTransferProgress(
                        label = "Downloading",
                        fileName = entry.name,
                        transferredBytes = 0L,
                        totalBytes = entry.size,
                    )
                )
            }
            var lastUiUpdateMs = 0L
            val result = runCatching {
                val out = appContext.contentResolver.openOutputStream(destinationUri, "w")
                    ?: error("Unable to open destination file")
                out.use { stream ->
                    client.downloadFile(
                        deviceId = deviceId,
                        remotePath = entry.path,
                        output = stream,
                        isCancelled = { !coroutineContext[Job]!!.isActive },
                        isPaused = { transferPaused },
                        onStatusChanged = { note ->
                            _state.update { s ->
                                val cur = s.activeTransfer ?: return@update s
                                s.copy(activeTransfer = cur.copy(isPaused = transferPaused, statusNote = note))
                            }
                        },
                        onProgress = { done, total ->
                            val now = System.currentTimeMillis()
                            if (now - lastUiUpdateMs >= 160L || (total > 0L && done >= total)) {
                                lastUiUpdateMs = now
                                _state.update { s ->
                                    val prevNote = s.activeTransfer?.statusNote
                                    s.copy(
                                        activeTransfer = RemoteTransferProgress(
                                            label = "Downloading",
                                            fileName = entry.name,
                                            transferredBytes = done,
                                            totalBytes = if (total > 0L) total else entry.size,
                                            isPaused = transferPaused,
                                            statusNote = prevNote,
                                        )
                                    )
                                }
                            }
                        },
                    ).getOrThrow()
                }
            }
            transferPaused = false
            _state.update { it.copy(activeTransfer = null) }
            result.onSuccess {
                onMessage("Saved ${entry.name}")
            }.onFailure { err ->
                if (err !is CancellationException) {
                    onMessage(err.message ?: "Download failed")
                }
            }
        }
    }

    fun uploadLocalFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val client = activeClient ?: return
        val deviceId = _state.value.selectedDeviceId
        val targetPath = _state.value.currentPath
        cancelActiveTransfer()
        transferJob = scope.launch(Dispatchers.IO) {
            var uploadedCount = 0
            var lastError: String? = null
            for (uri in uris) {
                val (fileName, fileSize) = queryUriMeta(uri)
                _state.update {
                    it.copy(
                        activeTransfer = RemoteTransferProgress(
                            label = "Uploading",
                            fileName = fileName,
                            transferredBytes = 0L,
                            totalBytes = fileSize,
                        )
                    )
                }
                var lastUiUpdateMs = 0L
                val res = runCatching {
                    val input = appContext.contentResolver.openInputStream(uri)
                        ?: error("Unable to read $fileName")
                    input.use { stream ->
                        client.uploadFile(
                            deviceId = deviceId,
                            targetDirPath = targetPath,
                            fileName = fileName,
                            totalSize = fileSize,
                            inputStream = stream,
                            isCancelled = { !coroutineContext[Job]!!.isActive },
                            isPaused = { transferPaused },
                            onStatusChanged = { note ->
                                _state.update { s ->
                                    val cur = s.activeTransfer ?: return@update s
                                    s.copy(activeTransfer = cur.copy(isPaused = transferPaused, statusNote = note))
                                }
                            },
                            onProgress = { done, total ->
                                val now = System.currentTimeMillis()
                                if (now - lastUiUpdateMs >= 160L || (total > 0L && done >= total)) {
                                    lastUiUpdateMs = now
                                    _state.update { s ->
                                        val prevNote = s.activeTransfer?.statusNote
                                        s.copy(
                                            activeTransfer = RemoteTransferProgress(
                                                label = "Uploading",
                                                fileName = fileName,
                                                transferredBytes = done,
                                                totalBytes = total,
                                                isPaused = transferPaused,
                                                statusNote = prevNote,
                                            )
                                        )
                                    }
                                }
                            },
                        ).getOrThrow()
                    }
                }
                if (res.isSuccess) {
                    uploadedCount++
                } else {
                    val err = res.exceptionOrNull()
                    if (err is CancellationException) {
                        transferPaused = false
                        _state.update { it.copy(activeTransfer = null) }
                        return@launch
                    }
                    lastError = err?.message ?: "Upload failed"
                }
            }
            transferPaused = false
            _state.update { it.copy(activeTransfer = null) }
            if (uploadedCount > 0) {
                onMessage(if (uploadedCount == 1) "Uploaded 1 file" else "Uploaded $uploadedCount files")
                loadRemoteDirectory(deviceId = deviceId, path = targetPath, refresh = true)
            } else if (lastError != null) {
                onMessage(lastError)
            }
        }
    }

    fun createRemoteFolder(folderName: String) {
        val client = activeClient ?: return
        val deviceId = _state.value.selectedDeviceId
        val parentPath = _state.value.currentPath
        scope.launch(Dispatchers.IO) {
            client.createFolder(deviceId, parentPath, folderName)
                .onSuccess {
                    onMessage("Created folder \"$folderName\"")
                    loadRemoteDirectory(deviceId, parentPath, refresh = true)
                }
                .onFailure { err ->
                    onMessage(err.message ?: "Unable to create folder")
                }
        }
    }

    fun togglePauseActiveTransfer() {
        val cur = _state.value.activeTransfer ?: return
        val nextPaused = !transferPaused
        transferPaused = nextPaused
        _state.update {
            it.copy(
                activeTransfer = cur.copy(
                    isPaused = nextPaused,
                    statusNote = if (nextPaused) "Paused" else null,
                )
            )
        }
    }

    fun cancelActiveTransfer() {
        transferPaused = false
        transferJob?.cancel()
        transferJob = null
        _state.update { it.copy(activeTransfer = null) }
    }

    fun openMediaPlayer(entry: RemoteFileEntry, resumeOverrideSec: Double? = null) {
        val client = activeClient ?: return
        val deviceId = _state.value.selectedDeviceId
        val deviceName = _state.value.devices.firstOrNull { it.id == deviceId }?.name
            ?: _state.value.connectedTitle
            ?: "Remote Servy"
        val streamUrl = client.streamUrlFor(deviceId, entry.path)
        val playableSiblings = _state.value.entries.filter {
            !it.isDirectory && (it.mediaKind == "VIDEO" || it.mediaKind == "AUDIO")
        }
        val queue = if (playableSiblings.any { it.path == entry.path }) {
            playableSiblings
        } else {
            listOf(entry)
        }
        val knownLocal = _state.value.continueWatching.firstOrNull {
            it.deviceId == deviceId && it.path == entry.path && (entry.size <= 0L || it.size == entry.size)
        }
        val initialResume = resumeOverrideSec ?: knownLocal?.positionSec ?: 0.0

        _state.update {
            it.copy(
                activePlayer = RemoteMediaPlayTarget(
                    file = entry,
                    deviceId = deviceId,
                    deviceName = deviceName,
                    streamUrl = streamUrl,
                    resumePositionSec = initialResume,
                    queue = queue,
                    okHttpClient = client.okHttpClient,
                )
            )
        }

        if (resumeOverrideSec == null && entry.mediaKind == "VIDEO") {
            scope.launch(Dispatchers.IO) {
                val remoteProgress = client.fetchPlaybackProgressForFile(deviceId, entry.path, entry.size).getOrNull()
                if (remoteProgress != null && remoteProgress.positionSec >= 5.0) {
                    _state.update { cur ->
                        val active = cur.activePlayer
                        if (active != null && active.file.path == entry.path && active.resumePositionSec < 1.0) {
                            cur.copy(activePlayer = active.copy(resumePositionSec = remoteProgress.positionSec))
                        } else {
                            cur
                        }
                    }
                }
            }
        }
    }

    fun openContinueWatchingItem(progress: RemotePlaybackProgress) {
        val fakeEntry = RemoteFileEntry(
            name = progress.fileName.ifBlank { progress.path.substringAfterLast('/') },
            path = progress.path,
            isDirectory = false,
            size = progress.size,
            lastModified = progress.updatedAtMs,
            mimeType = "video/*",
            mediaKind = "VIDEO",
        )
        val client = activeClient ?: return
        val deviceName = _state.value.devices.firstOrNull { it.id == progress.deviceId }?.name
            ?: _state.value.connectedTitle
            ?: "Remote Servy"
        val streamUrl = client.streamUrlFor(progress.deviceId, progress.path)
        _state.update {
            it.copy(
                selectedDeviceId = progress.deviceId,
                activePlayer = RemoteMediaPlayTarget(
                    file = fakeEntry,
                    deviceId = progress.deviceId,
                    deviceName = deviceName,
                    streamUrl = streamUrl,
                    resumePositionSec = progress.positionSec,
                    queue = listOf(fakeEntry),
                    okHttpClient = client.okHttpClient,
                )
            )
        }
    }

    fun saveRemotePlaybackProgress(
        deviceId: String,
        path: String,
        size: Long,
        fileName: String,
        positionSec: Double,
        durationSec: Double,
        explicitClear: Boolean = false,
    ) {
        val client = activeClient ?: return
        scope.launch(Dispatchers.IO) {
            client.savePlaybackProgress(
                deviceId = deviceId,
                path = path,
                size = size,
                fileName = fileName,
                positionSec = positionSec,
                durationSec = durationSec,
                explicitClear = explicitClear,
            )
            refreshContinueWatching(deviceId)
        }
    }

    fun clearContinueWatchingItem(progress: RemotePlaybackProgress) {
        saveRemotePlaybackProgress(
            deviceId = progress.deviceId,
            path = progress.path,
            size = progress.size,
            fileName = progress.fileName,
            positionSec = 0.0,
            durationSec = progress.durationSec,
            explicitClear = true,
        )
    }

    fun releaseActivePlayer() {
        _state.update { it.copy(activePlayer = null) }
    }

    fun onCleared() {
        cancelActiveTransfer()
        discovery.stopDiscovery()
        runCatching { activeClient?.close() }
        activeClient = null
    }

    private fun queryUriMeta(uri: Uri): Pair<String, Long> {
        var name = ""
        var size = 0L
        runCatching {
            appContext.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) name = cursor.getString(nameIdx).orEmpty()
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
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
        val fallback = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "file" } ?: "file"
        return (name.ifBlank { fallback }) to size.coerceAtLeast(0L)
    }
}
