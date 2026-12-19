package com.example.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import androidx.core.net.toUri
import android.text.format.Formatter
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.network.InterfaceKind
import com.example.security.QrCodeGenerator
import com.example.service.ServerStatus
import com.example.ui.components.QrCodeView
import com.example.ui.components.servyTvFocus
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalServyDarkTheme
import com.example.ui.theme.SteelLive
import com.example.ui.theme.SteelLiveLight
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    uiState: MainUiState,
    snackbarHostState: SnackbarHostState,
    onToggleServer: () -> Unit,
    onRefreshNetwork: () -> Unit,
    onSelectAddress: (Int) -> Unit,
    onRotateQr: () -> Unit = {},
    onRevokeSessions: () -> Unit = {},
    onRemoveSafFolder: (String) -> Unit,
    onToggleQuickShare: (Boolean) -> Unit,
    onSetEncryptionEnabled: (Boolean) -> Unit = {},
    onOpenFiles: (FolderSummary?) -> Unit,
    onOpenNearbyServy: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var copiedRecently by remember { mutableStateOf(false) }

    LaunchedEffect(copiedRecently) {
        if (copiedRecently) {
            delay(1800)
            copiedRecently = false
        }
    }

    val isRunning = uiState.server.status == ServerStatus.RUNNING
    val isStarting = uiState.server.status == ServerStatus.STARTING

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item {
                ServerControlCard(
                    uiState = uiState,
                    isRunning = isRunning,
                    isStarting = isStarting,
                    copiedRecently = copiedRecently,
                    onToggleServer = onToggleServer,
                    onRefreshNetwork = onRefreshNetwork,
                    onSelectAddress = onSelectAddress,
                    onRotateQr = onRotateQr,
                    onRevokeSessions = onRevokeSessions,
                    onSetEncryptionEnabled = onSetEncryptionEnabled,
                    onCopyUrl = { url ->
                        copyToClipboard(context, url, sensitive = false)
                        copiedRecently = true
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar("Address copied")
                        }
                    },
                    onCopyText = { label, text ->
                        copyToClipboard(context, text, sensitive = true)
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar("$label copied")
                        }
                    },
                    onOpenBrowser = { url ->
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                        }
                    },
                    onOpenHotspotSettings = {
                        DeviceSettingsNavigator.openHotspotSettings(context)
                    },
                    onOpenWifiSettings = {
                        DeviceSettingsNavigator.openWifiSettings(context)
                    },
                    onFixBackgroundProtection = {
                        if (!uiState.server.hasNotificationPermission) {
                            DeviceSettingsNavigator.openAppNotificationSettings(context)
                            coroutineScope.launch {
                                snackbarHostState.showSnackbar("Turn on Allow notifications for Servy")
                            }
                        } else {
                            DeviceSettingsNavigator.openAppBatterySettings(context)
                            val hint = context.getString(R.string.bg_tip_unrestricted)
                            coroutineScope.launch {
                                snackbarHostState.showSnackbar(hint)
                            }
                        }
                    },
                )
            }

            item {
                NearbyServyEntryCard(onOpenNearbyServy = onOpenNearbyServy)
            }

            item {
                SharedFoldersSection(
                    folders = uiState.folders,
                    includeQuickShare = uiState.settings.includeQuickShare,
                    hasOtherShares = uiState.settings.safFolders.isNotEmpty() || uiState.settings.sharedEntries.isNotEmpty(),
                    onRemoveSafFolder = onRemoveSafFolder,
                    onToggleQuickShare = onToggleQuickShare,
                    onOpenFiles = onOpenFiles,
                )
            }
        }
    }
}

@Composable
private fun ServerControlCard(
    uiState: MainUiState,
    isRunning: Boolean,
    isStarting: Boolean,
    copiedRecently: Boolean,
    onToggleServer: () -> Unit,
    onRefreshNetwork: () -> Unit,
    onSelectAddress: (Int) -> Unit,
    onRotateQr: () -> Unit,
    onRevokeSessions: () -> Unit,
    onSetEncryptionEnabled: (Boolean) -> Unit,
    onCopyUrl: (String) -> Unit,
    onCopyText: (String, String) -> Unit,
    onOpenBrowser: (String) -> Unit,
    onOpenHotspotSettings: () -> Unit,
    onOpenWifiSettings: () -> Unit,
    onFixBackgroundProtection: () -> Unit,
) {
    val context = LocalContext.current
    val addresses = uiState.server.addresses
    val activeAddr = uiState.server.activeAddress
    val scheme = if (uiState.server.encrypted) "https" else "http"
    val fullUrl = activeAddr?.let { "$scheme://${it.ip}:${uiState.server.port}" }
    val sessionToken = uiState.server.sessionToken
    val qrConnectUrl = if (isRunning && fullUrl != null && !sessionToken.isNullOrBlank()) {
        "$fullUrl/#s=$sessionToken"
    } else {
        null
    }
    val qrMatrix = remember(qrConnectUrl) {
        qrConnectUrl?.let { runCatching { QrCodeGenerator.encode(it) }.getOrNull() }
    }
    var showQrDialog by remember { mutableStateOf(false) }
    var showHotspotHttpDialog by remember { mutableStateOf(false) }

    LaunchedEffect(isRunning) {
        if (!isRunning) showQrDialog = false
    }

    val isDark = LocalServyDarkTheme.current
    val liveColor = if (isDark) SteelLiveLight else SteelLive

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (isRunning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (isRunning) liveColor else MaterialTheme.colorScheme.outline),
                    )
                    Text(
                        text = when {
                            isRunning && activeAddr != null -> "LIVE · ${activeAddr.kind.label.uppercase()}"
                            activeAddr != null -> "${activeAddr.kind.label.uppercase()} DETECTED"
                            else -> "NO LOCAL NETWORK"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isRunning) liveColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (isRunning && uiState.server.registeredDevicesCount > 0) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.testTag("device_hub_status_pill"),
                        ) {
                            Text(
                                text = "${uiState.server.onlineDevicesCount}/${uiState.server.registeredDevicesCount} REMOTE LIVE",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }

                val refreshAngle = if (uiState.server.isRefreshingNetwork) {
                    val transition = rememberInfiniteTransition(label = "refreshSpin")
                    val angle by transition.animateFloat(
                        initialValue = 0f,
                        targetValue = 360f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(durationMillis = 700, easing = LinearEasing),
                            repeatMode = RepeatMode.Restart,
                        ),
                        label = "refreshAngle",
                    )
                    angle
                } else {
                    0f
                }

                IconButton(
                    onClick = onRefreshNetwork,
                    enabled = !uiState.server.isRefreshingNetwork,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("refresh_network_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = stringResource(R.string.cd_refresh_network),
                        tint = if (uiState.server.isRefreshingNetwork) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier
                            .size(20.dp)
                            .graphicsLayer { rotationZ = refreshAngle },
                    )
                }
            }

            if (fullUrl != null) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = fullUrl,
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.titleLarge,
                        color = if (isRunning) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = isRunning) { onCopyUrl(fullUrl) },
                    )
                    if (uiState.settings.rotatePortOnStart) {
                        Text(
                            text = if (isRunning) {
                                "Active until stopped · next start rotates port & TLS key"
                            } else {
                                "Port & TLS identity rotate on every start/stop"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Enable Hotspot or Wi-Fi",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = onOpenHotspotSettings,
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("open_hotspot_settings_button"),
                        ) {
                            Text("Hotspot Settings")
                        }
                        TextButton(
                            onClick = onOpenWifiSettings,
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("open_wifi_settings_button"),
                        ) {
                            Text("Wi-Fi Settings")
                        }
                    }
                }
            }

            if (addresses.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    addresses.forEachIndexed { idx, addr ->
                        val selected = idx == uiState.server.selectedAddressIndex
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectAddress(idx) },
                            label = {
                                Text(
                                    text = if (addr.kind == InterfaceKind.HOTSPOT) "Hotspot · ${addr.ip}" else "${addr.kind.label} · ${addr.ip}",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                        )
                    }
                }
            }

            AnimatedVisibility(visible = isRunning && fullUrl != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = { fullUrl?.let(onCopyUrl) },
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("copy_url_button"),
                    ) {
                        Icon(
                            imageVector = if (copiedRecently) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                            contentDescription = stringResource(R.string.cd_copy_url),
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (copiedRecently) "Copied" else "Copy URL")
                    }
                    OutlinedButton(
                        onClick = { fullUrl?.let(onOpenBrowser) },
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("open_browser_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = stringResource(R.string.cd_open_in_browser),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            val hasLocalNetwork = activeAddr != null
            val canToggleServer = isServerToggleEnabled(uiState.server.status, hasLocalNetwork)

            val btnContainer by animateColorAsState(
                targetValue = if (isRunning) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.primary,
                label = "btnContainer",
            )
            val btnContent by animateColorAsState(
                targetValue = if (isRunning) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onPrimary,
                label = "btnContent",
            )

            Button(
                onClick = onToggleServer,
                enabled = canToggleServer,
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor = btnContainer,
                    contentColor = btnContent,
                    disabledContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
                    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("server_toggle_button"),
            ) {
                AnimatedContent(targetState = isRunning, label = "toggleIcon") { running ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = if (running) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                            contentDescription = stringResource(R.string.cd_toggle_server),
                        )
                        Text(
                            text = when {
                                isStarting -> "Starting Server..."
                                running -> "Stop Server"
                                else -> "Start Server"
                            },
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = needsBackgroundProtectionBanner(
                    hasNotificationPermission = uiState.server.hasNotificationPermission,
                    isIgnoringBatteryOptimizations = uiState.server.isIgnoringBatteryOptimizations,
                ),
            ) {
                val notifDenied = !uiState.server.hasNotificationPermission
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("background_protection_banner"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = if (notifDenied) Icons.Outlined.NotificationsOff else Icons.Outlined.BatteryAlert,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(18.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = if (notifDenied) "Notifications blocked" else "May pause when locked",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (notifDenied) {
                                    "Allow notifications so Android keeps the server alive"
                                } else {
                                    "Set Battery to Unrestricted to stay active across apps"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(
                            onClick = onFixBackgroundProtection,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("fix_background_button"),
                        ) {
                            Text("Fix")
                        }
                    }
                }
            }

            AnimatedVisibility(visible = activeAddr?.kind == InterfaceKind.HOTSPOT && uiState.server.encrypted) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("hotspot_http_notice_banner"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Speed,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.hotspot_http_title),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.hotspot_http_subtitle),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(
                            onClick = { showHotspotHttpDialog = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("hotspot_wire_speed_button"),
                        ) {
                            Text(stringResource(R.string.hotspot_http_action))
                        }
                    }
                }
            }

            AnimatedVisibility(visible = isRunning) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!uiState.server.encrypted) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("http_warning_banner"),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.WarningAmber,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Wire-Speed HTTP active (unencrypted). Only use on a trusted private Hotspot.",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = { onSetEncryptionEnabled(true) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("enable_https_button"),
                                ) {
                                    Text(
                                        text = stringResource(R.string.action_enable_https),
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }

                    if (qrMatrix != null && activeAddr != null && !sessionToken.isNullOrBlank()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            QrCodeView(
                                matrix = qrMatrix,
                                contentDescription = stringResource(R.string.cd_qr_connect),
                                modifier = Modifier
                                    .size(104.dp)
                                    .clickable { showQrDialog = true }
                                    .testTag("server_qr_code"),
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.QrCode2,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = "SINGLE-USE QR · 5M EXPIRY",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                Text(
                                    text = "${activeAddr.ip}:${uiState.server.port}",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("qr_ip_label"),
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = "Token: ••••••${sessionToken.takeLast(4)}",
                                        fontFamily = JetBrainsMonoFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("qr_token_label"),
                                    )
                                    IconButton(
                                        onClick = { onCopyText("Session token", sessionToken) },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("copy_session_token_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ContentCopy,
                                            contentDescription = stringResource(R.string.cd_copy_token),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                    IconButton(
                                        onClick = onRotateQr,
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("rotate_qr_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Refresh,
                                            contentDescription = stringResource(R.string.cd_rotate_qr),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                                Text(
                                    text = "Tap QR code to enlarge",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else if (activeAddr != null) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = "QR code used or expired",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Generate a fresh single-use QR to pair another browser",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            OutlinedButton(
                                onClick = onRotateQr,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("rotate_qr_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.QrCode2,
                                    contentDescription = stringResource(R.string.cd_rotate_qr),
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("New QR")
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "${uiState.server.activeConnections} active · " +
                                if (uiState.server.readOnlyMode) "Read-Only" else "Uploads On",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "${Formatter.formatShortFileSize(context, uiState.server.bytesTransferred)} transferred",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (uiState.settings.passcodeEnabled && uiState.server.activeSessions > 0) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "${uiState.server.activeSessions} signed-in browser${if (uiState.server.activeSessions == 1) "" else "s"}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(
                                onClick = onRevokeSessions,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("revoke_sessions_button"),
                            ) {
                                Text("Revoke All")
                            }
                        }
                    }
                    uiState.server.certFingerprint?.let { fp ->
                        Text(
                            text = "SHA-256 ${fp.take(23)}…",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (showHotspotHttpDialog) {
                AlertDialog(
                    onDismissRequest = { showHotspotHttpDialog = false },
                    icon = {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = null,
                        )
                    },
                    title = {
                        Text(stringResource(R.string.hotspot_http_dialog_title))
                    },
                    text = {
                        Text(stringResource(R.string.hotspot_http_dialog_body))
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                showHotspotHttpDialog = false
                                onSetEncryptionEnabled(false)
                            },
                            modifier = Modifier.testTag("confirm_hotspot_http_button"),
                        ) {
                            Text(stringResource(R.string.hotspot_http_dialog_confirm))
                        }
                    },
                    dismissButton = {
                        TextButton(
                            onClick = { showHotspotHttpDialog = false },
                            modifier = Modifier.testTag("cancel_hotspot_http_button"),
                        ) {
                            Text(stringResource(R.string.action_cancel))
                        }
                    },
                )
            }

            if (showQrDialog && qrMatrix != null && activeAddr != null && !sessionToken.isNullOrBlank() && qrConnectUrl != null) {
                Dialog(onDismissRequest = { showQrDialog = false }) {
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.testTag("qr_zoom_dialog"),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Text(
                                text = "Scan to Connect",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            QrCodeView(
                                matrix = qrMatrix,
                                contentDescription = stringResource(R.string.cd_qr_connect),
                                modifier = Modifier.size(228.dp),
                            )
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "${activeAddr.kind.label} · ${activeAddr.ip}:${uiState.server.port}",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.bodyMedium,
                                    textAlign = TextAlign.Center,
                                )
                                Text(
                                    text = "Single-use token · expires in 5 min (••••${sessionToken.takeLast(4)})",
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                OutlinedButton(
                                    onClick = { onCopyText("Quick-connect link", qrConnectUrl) },
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("copy_qr_link_button"),
                                ) {
                                    Text("Copy Link")
                                }
                                Button(
                                    onClick = { showQrDialog = false },
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("close_qr_dialog_button"),
                                ) {
                                    Text("Done")
                                }
                            }
                        }
                    }
                }
            }

            uiState.server.errorMessage?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun NearbyServyEntryCard(
    onOpenNearbyServy: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("nearby_servy_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.size(38.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Radar,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.nearby_servy_card_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.nearby_servy_card_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            OutlinedButton(
                onClick = onOpenNearbyServy,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .servyTvFocus(shape = MaterialTheme.shapes.small)
                    .testTag("open_nearby_servy_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Radar,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.nearby_servy_scan_button))
            }
        }
    }
}

@Composable
private fun SharedFoldersSection(
    folders: List<FolderSummary>,
    includeQuickShare: Boolean,
    hasOtherShares: Boolean,
    onRemoveSafFolder: (String) -> Unit,
    onToggleQuickShare: (Boolean) -> Unit,
    onOpenFiles: (FolderSummary?) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Recent Shared Items",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (!includeQuickShare) {
                TextButton(onClick = { onToggleQuickShare(true) }) {
                    Text("Quick Share", style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        if (folders.isNotEmpty()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                folders.forEachIndexed { index, folder ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenFiles(folder) }
                            .padding(vertical = 12.dp)
                            .testTag("open_folder_${folder.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Icon(
                            imageVector = if (folder.isSingleFile) Icons.AutoMirrored.Outlined.InsertDriveFile else Icons.Outlined.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = folder.name,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val detail = if (folder.itemCount != null) {
                                "${folder.subtitle} · ${folder.itemCount} items"
                            } else {
                                folder.subtitle
                            }
                            Text(
                                text = detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        if (!folder.isQuickShare) {
                            IconButton(
                                onClick = { onRemoveSafFolder(folder.id) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("remove_folder_button_${folder.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.cd_remove_folder),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        } else if (hasOtherShares && includeQuickShare) {
                            IconButton(
                                onClick = { onToggleQuickShare(false) },
                                modifier = Modifier.minimumInteractiveComponentSize(),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.cd_remove_folder),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        } else {
            Text(
                text = "No shared items yet. Share a folder or file from the Files tab.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
    }
}

private fun copyToClipboard(context: Context, text: String, sensitive: Boolean = false) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText(if (sensitive) "Servy Token" else "Servy URL", text)
    if (sensitive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply {
            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
    }
    cm.setPrimaryClip(clip)
}

internal fun isServerToggleEnabled(status: ServerStatus, hasLocalNetwork: Boolean): Boolean =
    status != ServerStatus.STARTING && (status == ServerStatus.RUNNING || hasLocalNetwork)

internal fun needsBackgroundProtectionBanner(
    hasNotificationPermission: Boolean,
    isIgnoringBatteryOptimizations: Boolean,
): Boolean = !hasNotificationPermission || !isIgnoringBatteryOptimizations

internal fun openAppBatterySettings(context: Context) {
    DeviceSettingsNavigator.openAppBatterySettings(context)
}
