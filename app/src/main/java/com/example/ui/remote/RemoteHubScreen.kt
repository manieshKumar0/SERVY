package com.example.ui.remote

import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.LaptopMac
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.servyTvFocus
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.network.DiscoveredServyPeer
import com.example.network.RemoteDeviceTab
import com.example.network.RemoteFileEntry
import com.example.network.RemotePlaybackProgress
import com.example.network.SavedPeerBookmark
import com.example.server.DeviceHubRegistry
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalServyDarkTheme
import com.example.ui.theme.PlayfairDisplayFamily
import com.example.ui.theme.ServyAmber
import com.example.ui.theme.SteelLive
import com.example.ui.theme.SteelLiveContainer
import com.example.ui.theme.SteelLiveDarkContainer
import com.example.ui.theme.SteelLiveLight

private val FILTER_TABS = listOf(
    "ALL" to "All",
    "VIDEO" to "Video",
    "AUDIO" to "Audio",
    "IMAGE" to "Images",
    "DOCUMENT" to "Docs",
)

@Composable
fun RemoteHubScreen(
    uiState: RemoteHubUiState,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onRefreshDiscovery: () -> Unit,
    onPauseDiscovery: () -> Unit,
    onResumeDiscovery: () -> Unit,
    onConnectDiscovered: (DiscoveredServyPeer) -> Unit,
    onConnectSavedPeer: (SavedPeerBookmark) -> Unit = {},
    onRenameSavedPeer: (String, String) -> Unit = { _, _ -> },
    onRemoveSavedPeer: (String) -> Unit = {},
    onConnectManual: (String) -> Unit,
    onAcceptTls: () -> Unit,
    onDismissTls: () -> Unit,
    onSubmitPin: (String) -> Unit,
    onDismissPin: () -> Unit,
    onDisconnect: () -> Unit,
    onSelectDevice: (String) -> Unit,
    onOpenPath: (String) -> Unit,
    onNavigateUpOrBack: () -> Boolean,
    onFilterChange: (String) -> Unit,
    onSearchChange: (String) -> Unit,
    onRefreshDirectory: () -> Unit,
    onDownloadToUri: (RemoteFileEntry, Uri) -> Unit,
    onUploadUris: (List<Uri>) -> Unit,
    onCreateFolder: (String) -> Unit,
    onTogglePauseTransfer: () -> Unit = {},
    onCancelTransfer: () -> Unit,
    onPlayEntry: (RemoteFileEntry) -> Unit,
    onPlayContinueWatching: (RemotePlaybackProgress) -> Unit,
    onClearContinueWatching: (RemotePlaybackProgress) -> Unit,
    onClosePlayer: () -> Unit,
    onSavePlaybackProgress: (deviceId: String, path: String, size: Long, fileName: String, positionSec: Double, durationSec: Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val activePlayer = uiState.activePlayer
    if (activePlayer != null) {
        RemoteMediaPlayerScreen(
            target = activePlayer,
            onBack = onClosePlayer,
            onPlayNext = onPlayEntry,
            onSaveProgress = onSavePlaybackProgress,
            modifier = modifier,
        )
        return
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> onResumeDiscovery()
                Lifecycle.Event.ON_STOP -> onPauseDiscovery()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    BackHandler {
        onNavigateUpOrBack()
    }

    var pendingDownloadEntry by remember { mutableStateOf<RemoteFileEntry?>(null) }
    val saveDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*"),
    ) { destUri ->
        val entry = pendingDownloadEntry
        pendingDownloadEntry = null
        if (entry != null && destUri != null) {
            onDownloadToUri(entry, destUri)
        }
    }

    val uploadFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            onUploadUris(uris)
        }
    }

    var showNewFolderDialog by remember { mutableStateOf(false) }

    val isConnected = uiState.connectedUrl != null

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Surface(color = MaterialTheme.colorScheme.background) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        IconButton(
                            onClick = {
                                if (isConnected) {
                                    onNavigateUpOrBack()
                                } else {
                                    onBack()
                                }
                            },
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .minimumInteractiveComponentSize()
                                .testTag("remote_hub_back_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = stringResource(R.string.cd_back),
                            )
                        }

                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(horizontal = 56.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = if (isConnected) {
                                    uiState.connectedTitle ?: stringResource(R.string.nearby_servy_title)
                                } else {
                                    stringResource(R.string.nearby_servy_title)
                                },
                                fontFamily = PlayfairDisplayFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 20.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (isConnected && uiState.connectedUrl != null) {
                                Text(
                                    text = uiState.connectedUrl,
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        if (isConnected) {
                            Row(
                                modifier = Modifier.align(Alignment.CenterEnd),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (uiState.canWrite) {
                                    IconButton(
                                        onClick = { showNewFolderDialog = true },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("remote_mkdir_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.CreateNewFolder,
                                            contentDescription = stringResource(R.string.cd_remote_mkdir),
                                        )
                                    }
                                    IconButton(
                                        onClick = { uploadFilesLauncher.launch(arrayOf("*/*")) },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("remote_upload_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.UploadFile,
                                            contentDescription = stringResource(R.string.cd_remote_upload),
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = onRefreshDirectory,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("remote_refresh_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Refresh,
                                        contentDescription = stringResource(R.string.cd_refresh_network),
                                    )
                                }
                            }
                        } else {
                            IconButton(
                                onClick = onRefreshDiscovery,
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .minimumInteractiveComponentSize()
                                    .testTag("refresh_nearby_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Refresh,
                                    contentDescription = stringResource(R.string.cd_refresh_nearby),
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        },
        modifier = modifier.fillMaxSize(),
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            if (!isConnected) {
                DiscoveryAndConnectContent(
                    uiState = uiState,
                    onConnectDiscovered = onConnectDiscovered,
                    onConnectSavedPeer = onConnectSavedPeer,
                    onRenameSavedPeer = onRenameSavedPeer,
                    onRemoveSavedPeer = onRemoveSavedPeer,
                    onConnectManual = onConnectManual,
                    onRefreshDiscovery = onRefreshDiscovery,
                    modifier = Modifier.widthIn(max = 680.dp),
                )
            } else {
                RemoteBrowserContent(
                    uiState = uiState,
                    onDisconnect = onDisconnect,
                    onSelectDevice = onSelectDevice,
                    onOpenPath = onOpenPath,
                    onFilterChange = onFilterChange,
                    onSearchChange = onSearchChange,
                    onDownload = { entry ->
                        pendingDownloadEntry = entry
                        saveDocumentLauncher.launch(entry.name)
                    },
                    onPlayEntry = onPlayEntry,
                    onPlayContinueWatching = onPlayContinueWatching,
                    onClearContinueWatching = onClearContinueWatching,
                    onTogglePauseTransfer = onTogglePauseTransfer,
                    onCancelTransfer = onCancelTransfer,
                    modifier = Modifier.widthIn(max = 720.dp),
                )
            }
        }
    }

    // TLS Trust-On-First-Use Verification Dialog
    uiState.tlsPrompt?.let { prompt ->
        TlsVerifyDialog(
            prompt = prompt,
            onTrust = onAcceptTls,
            onCancel = onDismissTls,
        )
    }

    // Remote PIN Unlock Dialog
    uiState.pinPrompt?.let { prompt ->
        PinEntryDialog(
            prompt = prompt,
            onSubmit = onSubmitPin,
            onCancel = onDismissPin,
        )
    }

    if (showNewFolderDialog) {
        NewRemoteFolderDialog(
            onCreate = { name ->
                showNewFolderDialog = false
                onCreateFolder(name)
            },
            onDismiss = { showNewFolderDialog = false },
        )
    }
}

@Composable
private fun DiscoveryAndConnectContent(
    uiState: RemoteHubUiState,
    onConnectDiscovered: (DiscoveredServyPeer) -> Unit,
    onConnectSavedPeer: (SavedPeerBookmark) -> Unit,
    onRenameSavedPeer: (String, String) -> Unit,
    onRemoveSavedPeer: (String) -> Unit,
    onConnectManual: (String) -> Unit,
    onRefreshDiscovery: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var manualAddress by remember { mutableStateOf("") }
    var editingPeer by remember { mutableStateOf<SavedPeerBookmark?>(null) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("nearby_discovery_list"),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (uiState.savedPeers.isNotEmpty()) {
            item(key = "saved_peers_header") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Bookmark,
                        contentDescription = null,
                        tint = ServyAmber,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "SAVED TRUSTED HUBS",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(uiState.savedPeers, key = { "saved_${it.id}" }) { bookmark ->
                val isOnline = uiState.discoveredPeers.any { peer ->
                    (peer.host.equals(bookmark.host, ignoreCase = true) && peer.port == bookmark.port) ||
                        (!bookmark.pinnedFingerprintHex.isNullOrBlank() &&
                            peer.advertisedFingerprintHex.equals(bookmark.pinnedFingerprintHex, ignoreCase = true))
                }
                SavedPeerCard(
                    bookmark = bookmark,
                    isOnline = isOnline,
                    isConnecting = uiState.isConnecting,
                    onConnect = { onConnectSavedPeer(bookmark) },
                    onRename = { editingPeer = bookmark },
                    onRemove = { onRemoveSavedPeer(bookmark.id) },
                )
            }
        }

        item(key = "scan_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Radar,
                        contentDescription = null,
                        tint = if (uiState.isScanning) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = if (uiState.isScanning) {
                            "SCANNING WI-FI / LAN (_servy._tcp)"
                        } else {
                            "NEARBY SERVY SERVERS"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (uiState.isScanning) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        uiState.scanError?.let { err ->
            item(key = "scan_error") {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        }

        if (uiState.discoveredPeers.isEmpty()) {
            item(key = "empty_peers") {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Devices,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(32.dp),
                        )
                        Text(
                            text = if (uiState.isScanning) "Searching for nearby Servy hubs…" else "No nearby Servy servers found yet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Start Servy on another Android phone, tablet, or TV connected to the same Wi-Fi network, or connect manually below.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                            onClick = onRefreshDiscovery,
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Text("Scan Again")
                        }
                    }
                }
            }
        } else {
            items(uiState.discoveredPeers, key = { it.stableKey }) { peer ->
                DiscoveredPeerCard(
                    peer = peer,
                    isConnecting = uiState.isConnecting,
                    onConnect = { onConnectDiscovered(peer) },
                )
            }
        }

        item(key = "manual_connect_card") {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Link,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Connect Manually (IP, URL, or QR Link)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Text(
                        text = "Useful over Mobile Hotspot or if router AP isolation blocks multicast discovery. Paste a full QR quick-connect URL or enter 192.168.x.x:port.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = manualAddress,
                        onValueChange = { manualAddress = it },
                        label = { Text("Server address or link") },
                        placeholder = { Text("https://192.168.1.42:18443") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Go,
                        ),
                        keyboardActions = KeyboardActions(
                            onGo = {
                                if (manualAddress.isNotBlank() && !uiState.isConnecting) {
                                    onConnectManual(manualAddress)
                                }
                            },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_server_input"),
                    )
                    uiState.connectError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Button(
                        onClick = { onConnectManual(manualAddress) },
                        enabled = manualAddress.isNotBlank() && !uiState.isConnecting,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("manual_connect_button"),
                    ) {
                        if (uiState.isConnecting) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Connecting…")
                        } else {
                            Text("Connect")
                        }
                    }
                }
            }
        }
    }

    editingPeer?.let { target ->
        RenameSavedPeerDialog(
            initialName = target.displayName,
            onSave = { nextName ->
                onRenameSavedPeer(target.id, nextName)
                editingPeer = null
            },
            onDismiss = { editingPeer = null },
        )
    }
}

@Composable
private fun SavedPeerCard(
    bookmark: SavedPeerBookmark,
    isOnline: Boolean,
    isConnecting: Boolean,
    onConnect: () -> Unit,
    onRename: () -> Unit,
    onRemove: () -> Unit,
) {
    val isDark = LocalServyDarkTheme.current
    val liveColor = if (isDark) SteelLiveLight else SteelLive
    val liveBg = if (isDark) SteelLiveDarkContainer else SteelLiveContainer

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (isOnline) liveColor.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .servyTvFocus(shape = MaterialTheme.shapes.large)
            .testTag("saved_peer_card_${bookmark.port}"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (isOnline) liveBg else MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Bookmark,
                            contentDescription = null,
                            tint = if (isOnline) liveColor else ServyAmber,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = bookmark.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = bookmark.baseUrl,
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Button(
                    onClick = onConnect,
                    enabled = !isConnecting,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("connect_saved_peer_button_${bookmark.port}"),
                ) {
                    Text("Connect")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isOnline) {
                        PeerBadge(icon = null, label = "Online")
                    }
                    PeerBadge(
                        icon = if (bookmark.encrypted) Icons.Outlined.VerifiedUser else Icons.Outlined.LockOpen,
                        label = if (bookmark.encrypted) {
                            bookmark.formattedFingerprintShort?.let { "Pinned $it" } ?: "TLS"
                        } else {
                            "HTTP"
                        },
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onRename,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("rename_saved_peer_${bookmark.port}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = "Rename saved hub",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(
                        onClick = onRemove,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("remove_saved_peer_${bookmark.port}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "Forget saved hub",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RenameSavedPeerDialog(
    initialName: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember(initialName) { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename Saved Hub") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(64) },
                label = { Text("Alias") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("rename_saved_peer_input"),
            )
        },
        confirmButton = {
            Button(
                onClick = { onSave(text) },
                enabled = text.isNotBlank(),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun DiscoveredPeerCard(
    peer: DiscoveredServyPeer,
    isConnecting: Boolean,
    onConnect: () -> Unit,
) {
    val isDark = LocalServyDarkTheme.current
    val liveColor = if (isDark) SteelLiveLight else SteelLive
    val liveBg = if (isDark) SteelLiveDarkContainer else SteelLiveContainer

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .servyTvFocus(shape = MaterialTheme.shapes.large)
            .testTag("discovered_peer_card_${peer.port}"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = liveBg,
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Smartphone,
                            contentDescription = null,
                            tint = liveColor,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = peer.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = peer.baseUrl,
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Button(
                    onClick = onConnect,
                    enabled = !isConnecting,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("connect_peer_button_${peer.port}"),
                ) {
                    Text("Connect")
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PeerBadge(
                    icon = if (peer.encrypted) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                    label = if (peer.encrypted) "TLS" else "HTTP",
                )
                PeerBadge(
                    icon = null,
                    label = if (peer.pinRequired) "PIN Lock" else "Open",
                )
                PeerBadge(
                    icon = null,
                    label = if (peer.readOnly) "Read-Only" else "Uploads On",
                )
                if (peer.advertisedFingerprintHex != null) {
                    PeerBadge(
                        icon = Icons.Outlined.VerifiedUser,
                        label = peer.advertisedFingerprintHex.take(8).uppercase(),
                    )
                }
            }
        }
    }
}

@Composable
private fun PeerBadge(icon: androidx.compose.ui.graphics.vector.ImageVector?, label: String) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(12.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RemoteBrowserContent(
    uiState: RemoteHubUiState,
    onDisconnect: () -> Unit,
    onSelectDevice: (String) -> Unit,
    onOpenPath: (String) -> Unit,
    onFilterChange: (String) -> Unit,
    onSearchChange: (String) -> Unit,
    onDownload: (RemoteFileEntry) -> Unit,
    onPlayEntry: (RemoteFileEntry) -> Unit,
    onPlayContinueWatching: (RemotePlaybackProgress) -> Unit,
    onClearContinueWatching: (RemotePlaybackProgress) -> Unit,
    onTogglePauseTransfer: () -> Unit,
    onCancelTransfer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val progressByPath = remember(uiState.continueWatching) {
        uiState.continueWatching.associateBy { it.path }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("remote_browser_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Connected status + Disconnect strip
        item(key = "connected_banner") {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = if (uiState.connectedEncrypted) Icons.Outlined.VerifiedUser else Icons.Outlined.LockOpen,
                            contentDescription = null,
                            tint = if (uiState.connectedEncrypted) SteelLive else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Column {
                            Text(
                                text = if (uiState.connectedEncrypted) "Pinned TLS Session" else "Unencrypted HTTP Session",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            val subtitle = uiState.connectedFingerprintFormatted?.take(23)?.plus("…")
                                ?: if (uiState.canWrite) "Read & Write enabled" else "Read-Only"
                            Text(
                                text = subtitle,
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onDisconnect,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("remote_disconnect_button"),
                    ) {
                        Text("Disconnect")
                    }
                }
            }
        }

        // Active upload/download progress card
        uiState.activeTransfer?.let { transfer ->
            item(key = "active_transfer") {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "${transfer.label}: ${transfer.fileName}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(
                                    onClick = onTogglePauseTransfer,
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("remote_transfer_pause_button"),
                                ) {
                                    Text(if (transfer.isPaused) "Resume" else "Pause")
                                }
                                TextButton(
                                    onClick = onCancelTransfer,
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("remote_transfer_cancel_button"),
                                ) {
                                    Text("Cancel")
                                }
                            }
                        }
                        val frac = transfer.fraction
                        if (frac != null) {
                            LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = if (transfer.totalBytes > 0L) {
                                    "${Formatter.formatShortFileSize(context, transfer.transferredBytes)} / ${Formatter.formatShortFileSize(context, transfer.totalBytes)}"
                                } else {
                                    Formatter.formatShortFileSize(context, transfer.transferredBytes)
                                },
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            transfer.statusNote?.takeIf { it.isNotBlank() }?.let { note ->
                                Text(
                                    text = note,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = if (transfer.isPaused) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        ServyAmber
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Remote Device Switcher (+ Add Device laptops connected to peer Servy)
        if (uiState.devices.size > 1) {
            item(key = "device_switcher") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    uiState.devices.filter { it.online || it.id == DeviceHubRegistry.PHONE_DEVICE_ID }.forEach { dev ->
                        val selected = dev.id == uiState.selectedDeviceId
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectDevice(dev.id) },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (dev.id == DeviceHubRegistry.PHONE_DEVICE_ID) Icons.Outlined.Smartphone else Icons.Outlined.LaptopMac,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = { Text(dev.name) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                        )
                    }
                }
            }
        }

        // Continue Watching Strip
        if (uiState.continueWatching.isNotEmpty() && (uiState.filterKind == "ALL" || uiState.filterKind == "VIDEO")) {
            item(key = "continue_watching_strip") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "CONTINUE WATCHING",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(uiState.continueWatching, key = { "${it.deviceId}:${it.path}" }) { item ->
                            Surface(
                                onClick = { onPlayContinueWatching(item) },
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .width(220.dp)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .servyTvFocus(shape = MaterialTheme.shapes.medium),
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.PlayCircle,
                                                contentDescription = null,
                                                tint = ServyAmber,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Text(
                                                text = item.fileName.ifBlank { item.path.substringAfterLast('/') },
                                                style = MaterialTheme.typography.labelLarge,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        IconButton(
                                            onClick = { onClearContinueWatching(item) },
                                            modifier = Modifier.minimumInteractiveComponentSize(),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Close,
                                                contentDescription = stringResource(R.string.cd_remove_folder),
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                    LinearProgressIndicator(
                                        progress = { item.progressFraction },
                                        color = ServyAmber,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    Text(
                                        text = "Resume at ${formatDurationSec(item.positionSec)}" +
                                            if (item.durationSec > 1.0) " / ${formatDurationSec(item.durationSec)}" else "",
                                        fontFamily = JetBrainsMonoFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Category Filters + Search
        item(key = "filter_and_search") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FILTER_TABS.forEach { (key, label) ->
                        FilterChip(
                            selected = uiState.filterKind == key,
                            onClick = { onFilterChange(key) },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                        )
                    }
                }
                OutlinedTextField(
                    value = uiState.searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = { Text("Search remote files…") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = {
                        if (uiState.searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { onSearchChange("") },
                                modifier = Modifier.minimumInteractiveComponentSize(),
                            ) {
                                Icon(Icons.Outlined.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // Breadcrumbs
        item(key = "breadcrumbs") {
            val segments = uiState.currentPath.trim('/').split('/').filter { it.isNotEmpty() }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "Root",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clickable { onOpenPath("/") }
                        .padding(horizontal = 6.dp, vertical = 12.dp),
                )
                segments.forEachIndexed { idx, seg ->
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(16.dp),
                    )
                    val target = "/" + segments.take(idx + 1).joinToString("/")
                    val isLast = idx == segments.lastIndex
                    Text(
                        text = seg,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isLast) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable(enabled = !isLast) { onOpenPath(target) }
                            .padding(horizontal = 6.dp, vertical = 12.dp),
                    )
                }
            }
        }

        if (uiState.isLoadingFiles) {
            item(key = "loading_files") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }
        } else if (uiState.filesError != null) {
            item(key = "files_error") {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Text(
                        text = uiState.filesError,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        } else if (uiState.entries.isEmpty()) {
            item(key = "files_empty") {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "No matching items in this folder.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp),
                    )
                }
            }
        } else {
            itemsIndexed(uiState.entries, key = { _, e -> e.path }) { idx, entry ->
                val savedProgress = progressByPath[entry.path]
                RemoteEntryRow(
                    entry = entry,
                    savedProgress = savedProgress,
                    onClick = {
                        if (entry.isDirectory) {
                            onOpenPath(entry.path)
                        } else if (entry.mediaKind == "VIDEO" || entry.mediaKind == "AUDIO") {
                            onPlayEntry(entry)
                        } else {
                            onDownload(entry)
                        }
                    },
                    onPlay = { onPlayEntry(entry) },
                    onDownload = { onDownload(entry) },
                )
                if (idx < uiState.entries.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

@Composable
private fun RemoteEntryRow(
    entry: RemoteFileEntry,
    savedProgress: RemotePlaybackProgress?,
    onClick: () -> Unit,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
) {
    val context = LocalContext.current
    val isPlayable = !entry.isDirectory && (entry.mediaKind == "VIDEO" || entry.mediaKind == "AUDIO")
    val icon = when {
        entry.isDirectory -> Icons.Outlined.Folder
        entry.mediaKind == "VIDEO" -> Icons.Outlined.Movie
        entry.mediaKind == "AUDIO" -> Icons.Outlined.AudioFile
        entry.mediaKind == "IMAGE" -> Icons.Outlined.Image
        entry.mediaKind == "DOCUMENT" -> Icons.Outlined.Description
        else -> Icons.AutoMirrored.Outlined.InsertDriveFile
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .servyTvFocus(shape = MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (entry.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (entry.isDirectory) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!entry.isDirectory) {
                val meta = buildString {
                    append(Formatter.formatShortFileSize(context, entry.size))
                    if (savedProgress != null && savedProgress.positionSec >= 5.0) {
                        append(" · Resume ${formatDurationSec(savedProgress.positionSec)}")
                    }
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (savedProgress != null) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (savedProgress != null && savedProgress.progressFraction > 0f) {
                    LinearProgressIndicator(
                        progress = { savedProgress.progressFraction },
                        color = ServyAmber,
                        modifier = Modifier
                            .fillMaxWidth(0.6f)
                            .height(3.dp),
                    )
                }
            }
        }
        if (isPlayable) {
            IconButton(
                onClick = onPlay,
                modifier = Modifier.minimumInteractiveComponentSize(),
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = "Play in Media3",
                    tint = ServyAmber,
                )
            }
        }
        if (!entry.isDirectory) {
            IconButton(
                onClick = onDownload,
                modifier = Modifier.minimumInteractiveComponentSize(),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Download,
                    contentDescription = "Save file to phone",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TlsVerifyDialog(
    prompt: TlsVerificationPrompt,
    onTrust: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        icon = {
            Icon(
                imageVector = if (prompt.probe.matchesAdvertisedFingerprint == false) {
                    Icons.Outlined.WarningAmber
                } else {
                    Icons.Outlined.VerifiedUser
                },
                contentDescription = null,
                tint = if (prompt.probe.matchesAdvertisedFingerprint == false) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primary
                },
            )
        },
        title = { Text("Verify TLS Certificate") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "${prompt.displayName} (${prompt.host}:${prompt.port}) presented a self-signed certificate:",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Text(
                        text = prompt.probe.formattedFingerprint,
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(10.dp),
                    )
                }
                val matchNote = when (prompt.probe.matchesAdvertisedFingerprint) {
                    true -> "Matches the fingerprint broadcast by LAN mDNS discovery."
                    false -> "WARNING: Fingerprint differs from the LAN broadcast! Check the host phone's Home card before continuing."
                    null -> "Compare this SHA-256 fingerprint with the host phone's Home card before trusting."
                }
                Text(
                    text = matchNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (prompt.probe.matchesAdvertisedFingerprint == false) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onTrust,
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("trust_tls_cert_button"),
            ) {
                Text("Trust & Connect")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onCancel,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun PinEntryDialog(
    prompt: PinAuthPrompt,
    onSubmit: (String) -> Unit,
    onCancel: () -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Enter Access PIN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Enter the 6-digit Browser PIN shown in Settings on ${prompt.displayName}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it },
                    label = { Text("Access PIN") },
                    singleLine = true,
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.NumberPassword,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (pin.isNotBlank() && !prompt.isSubmitting) onSubmit(pin)
                        },
                    ),
                    trailingIcon = {
                        IconButton(
                            onClick = { visible = !visible },
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Icon(
                                imageVector = if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = stringResource(R.string.cd_toggle_pin_visibility),
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("remote_pin_input"),
                )
                prompt.errorMessage?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(pin) },
                enabled = pin.isNotBlank() && !prompt.isSubmitting,
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("remote_pin_submit_button"),
            ) {
                Text(if (prompt.isSubmitting) "Unlocking…" else "Unlock")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onCancel,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun NewRemoteFolderDialog(
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Folder") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Folder name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name.trim()) },
                enabled = name.trim().isNotEmpty(),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
