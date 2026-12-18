package com.example.ui

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LaptopMac
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.server.ClientPeerSnapshot
import com.example.server.DeviceHubRegistry
import com.example.server.DeviceTabSnapshot
import com.example.server.DeviceTimelineEvent
import com.example.server.TransferActivity
import com.example.service.ServerRuntimeState
import com.example.service.ServerStatus
import com.example.ui.theme.LocalServyDarkTheme
import com.example.ui.theme.SteelAlert
import com.example.ui.theme.SteelLive
import com.example.ui.theme.SteelLiveContainer
import com.example.ui.theme.SteelLiveDarkContainer
import com.example.ui.theme.SteelLiveLight
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal const val ACTIVITY_SUMMARY_PREVIEW_LIMIT = 5

internal fun <T> capActivitySection(
    items: List<T>,
    limit: Int = ACTIVITY_SUMMARY_PREVIEW_LIMIT,
): List<T> = if (limit <= 0) emptyList() else items.take(limit)

internal fun visibleActivitySectionsFor(filter: ActivityDetailSection): Set<ActivityDetailSection> =
    when (filter) {
        ActivityDetailSection.ALL -> setOf(
            ActivityDetailSection.DEVICES,
            ActivityDetailSection.VIEWERS,
            ActivityDetailSection.TRANSFERS,
            ActivityDetailSection.HISTORY,
        )
        else -> setOf(filter)
    }

@Composable
fun ActivityScreen(
    server: ServerRuntimeState,
    selectedDetailSection: ActivityDetailSection? = null,
    onOpenDetailSection: (ActivityDetailSection) -> Unit = {},
    onSelectDetailSection: (ActivityDetailSection) -> Unit = {},
    onSendFilesToDevice: (deviceId: String, targetPath: String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val isDark = LocalServyDarkTheme.current
    val liveColor = if (isDark) SteelLiveLight else SteelLive
    val isRunning = server.status == ServerStatus.RUNNING
    val telemetry = server.hubTelemetry
    val devices = telemetry.devices
    val clients = telemetry.clients
    val timeline = telemetry.timeline
    val recentActivities = server.recentActivities

    val anyHostOnline = isRunning || devices.any { it.online }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(anyHostOnline) {
        nowMs = System.currentTimeMillis()
        while (anyHostOnline) {
            delay(1_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    val expandedDeviceIds = remember { mutableStateMapOf<String, Boolean>() }

    val onlineDevicesCount = devices.count { it.online }
    val totalDevicesCount = devices.size
    val totalBytesSharedAll = maxOf(telemetry.totalHubBytes, server.bytesTransferred)
    val maxDeviceBytes = devices.maxOfOrNull { it.totalBytesShared }?.coerceAtLeast(1L) ?: 1L
    val liveClientsCount = clients.count { it.activeSockets > 0 }

    val isDetailView = selectedDetailSection != null
    val visibleSections = if (selectedDetailSection == null) {
        visibleActivitySectionsFor(ActivityDetailSection.ALL)
    } else {
        visibleActivitySectionsFor(selectedDetailSection)
    }

    val visibleDevices = if (isDetailView) devices else capActivitySection(devices)
    val visibleClients = if (isDetailView) clients else capActivitySection(clients)
    val visibleTransfers = if (isDetailView) recentActivities else capActivitySection(recentActivities)
    val visibleTimeline = if (isDetailView) timeline else capActivitySection(timeline)

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .testTag(if (isDetailView) "activity_detail_list" else "activity_list"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!isDetailView) {
                // Summary Bento Strip (shown on the main Activity tab)
                item(key = "summary_bento") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max)
                            .testTag("summary_bento_row"),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TelemetryBentoCard(
                            label = "HOSTS",
                            value = if (totalDevicesCount > 0) "$onlineDevicesCount/$totalDevicesCount" else if (isRunning) "1/1" else "0",
                            subtext = when {
                                isRunning && onlineDevicesCount > 1 -> "${onlineDevicesCount - 1} remote"
                                isRunning -> "Hub live"
                                totalDevicesCount > 0 -> "$totalDevicesCount offline"
                                else -> "Offline"
                            },
                            accentColor = if (onlineDevicesCount > 0) liveColor else null,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        TelemetryBentoCard(
                            label = "SHARED",
                            value = Formatter.formatShortFileSize(context, totalBytesSharedAll),
                            subtext = "${telemetry.totalTransfersCount} transfers",
                            accentColor = null,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        TelemetryBentoCard(
                            label = "VIEWERS",
                            value = if (liveClientsCount > 0) "$liveClientsCount" else "${clients.size}",
                            subtext = if (liveClientsCount > 0) "${server.activeConnections} active" else "Seen",
                            accentColor = if (liveClientsCount > 0) liveColor else null,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        TelemetryBentoCard(
                            label = "SESSIONS",
                            value = "${telemetry.lifetimeSessions}",
                            subtext = if (isRunning && telemetry.hubStartedAtMs > 0L) {
                                formatElapsedClock(nowMs - telemetry.hubStartedAtMs)
                            } else {
                                "All-time"
                            },
                            accentColor = if (isRunning) MaterialTheme.colorScheme.tertiary else null,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    }
                }
            } else {
                // Inner All-Activities Page Filter Bar at top
                item(key = "detail_filter_bar") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .testTag("detail_filter_bar"),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ActivityFilterChip(
                            label = "All",
                            selected = selectedDetailSection == ActivityDetailSection.ALL,
                            onClick = { onSelectDetailSection(ActivityDetailSection.ALL) },
                            testTag = "detail_filter_all",
                        )
                        ActivityFilterChip(
                            label = "Devices ($totalDevicesCount)",
                            selected = selectedDetailSection == ActivityDetailSection.DEVICES,
                            onClick = { onSelectDetailSection(ActivityDetailSection.DEVICES) },
                            testTag = "detail_filter_devices",
                        )
                        ActivityFilterChip(
                            label = "Viewers (${clients.size})",
                            selected = selectedDetailSection == ActivityDetailSection.VIEWERS,
                            onClick = { onSelectDetailSection(ActivityDetailSection.VIEWERS) },
                            testTag = "detail_filter_viewers",
                        )
                        ActivityFilterChip(
                            label = "Transfers (${recentActivities.size})",
                            selected = selectedDetailSection == ActivityDetailSection.TRANSFERS,
                            onClick = { onSelectDetailSection(ActivityDetailSection.TRANSFERS) },
                            testTag = "detail_filter_transfers",
                        )
                        ActivityFilterChip(
                            label = "History (${timeline.size})",
                            selected = selectedDetailSection == ActivityDetailSection.HISTORY,
                            onClick = { onSelectDetailSection(ActivityDetailSection.HISTORY) },
                            testTag = "detail_filter_history",
                        )
                    }
                }
            }

            // 1. Devices on Central Hub
            if (ActivityDetailSection.DEVICES in visibleSections) {
                item(key = "devices_header") {
                    val subtitle = if (!isDetailView && devices.size > ACTIVITY_SUMMARY_PREVIEW_LIMIT) {
                        "Showing ${visibleDevices.size} of ${devices.size} · $onlineDevicesCount online"
                    } else {
                        "$onlineDevicesCount online · ${devices.size} total"
                    }
                    SectionLabelRow(
                        title = "CENTRAL HUB DEVICES",
                        subtitle = subtitle,
                        onViewAll = if (!isDetailView) {
                            { onOpenDetailSection(ActivityDetailSection.DEVICES) }
                        } else {
                            null
                        },
                        viewAllTag = "view_all_devices",
                    )
                }
                if (visibleDevices.isEmpty()) {
                    item(key = "devices_empty") {
                        EmptySectionCard(
                            icon = Icons.Outlined.Devices,
                            title = "No device telemetry recorded yet",
                            subtitle = "Start the central hub or connect a remote device tab to see live status and sharing stats.",
                        )
                    }
                } else {
                    itemsIndexed(visibleDevices, key = { _, d -> "device_${d.id}" }) { _, device ->
                        val isExpanded = expandedDeviceIds[device.id] == true
                        val deviceEvents = remember(timeline, device.id) {
                            timeline.filter { it.deviceId == device.id }.take(8)
                        }
                        DeviceTelemetryCard(
                            device = device,
                            nowMs = nowMs,
                            maxDeviceBytes = maxDeviceBytes,
                            phoneUploadBytes = if (device.id == DeviceHubRegistry.PHONE_DEVICE_ID) telemetry.phoneBytesUploaded else 0L,
                            expanded = isExpanded,
                            deviceEvents = deviceEvents,
                            onToggleExpand = {
                                expandedDeviceIds[device.id] = !isExpanded
                            },
                            onSendFiles = { targetPath ->
                                onSendFilesToDevice(device.id, targetPath)
                            },
                        )
                    }
                }
            }

            // 2. Connected & Known Browser Viewers
            if (ActivityDetailSection.VIEWERS in visibleSections) {
                item(key = "viewers_header") {
                    val subtitle = if (!isDetailView && clients.size > ACTIVITY_SUMMARY_PREVIEW_LIMIT) {
                        "Showing ${visibleClients.size} of ${clients.size}"
                    } else {
                        "${clients.size} device${if (clients.size == 1) "" else "s"}"
                    }
                    SectionLabelRow(
                        title = "CONNECTED & KNOWN VIEWERS",
                        subtitle = subtitle,
                        onViewAll = if (!isDetailView) {
                            { onOpenDetailSection(ActivityDetailSection.VIEWERS) }
                        } else {
                            null
                        },
                        viewAllTag = "view_all_viewers",
                    )
                }
                if (visibleClients.isEmpty()) {
                    item(key = "viewers_empty") {
                        EmptySectionCard(
                            icon = Icons.Outlined.Sensors,
                            title = "No browser viewers connected yet",
                            subtitle = "Phones, laptops, or TVs that open Servy's web address will appear here with traffic and session details.",
                        )
                    }
                } else {
                    item(key = "viewers_card") {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                visibleClients.forEachIndexed { idx, peer ->
                                    if (idx > 0) {
                                        HorizontalDivider(
                                            color = MaterialTheme.colorScheme.outlineVariant,
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                        )
                                    }
                                    ViewerPeerRow(peer = peer, nowMs = nowMs)
                                }
                            }
                        }
                    }
                }
            }

            // 3. Current Session Transfers
            if (ActivityDetailSection.TRANSFERS in visibleSections &&
                (isDetailView || recentActivities.isNotEmpty())
            ) {
                item(key = "recent_transfers_header") {
                    val subtitle = if (!isDetailView && recentActivities.size > ACTIVITY_SUMMARY_PREVIEW_LIMIT) {
                        "Latest ${visibleTransfers.size} of ${recentActivities.size}"
                    } else {
                        "${recentActivities.size} transfer${if (recentActivities.size == 1) "" else "s"}"
                    }
                    SectionLabelRow(
                        title = "RECENT SESSION TRANSFERS",
                        subtitle = subtitle,
                        onViewAll = if (!isDetailView) {
                            { onOpenDetailSection(ActivityDetailSection.TRANSFERS) }
                        } else {
                            null
                        },
                        viewAllTag = "view_all_transfers",
                    )
                }
                if (visibleTransfers.isEmpty()) {
                    item(key = "recent_transfers_empty") {
                        EmptySectionCard(
                            icon = Icons.Outlined.SwapVert,
                            title = "No session transfers yet",
                            subtitle = "Downloads, uploads, and media streams during this server session appear here.",
                        )
                    }
                } else {
                    item(key = "recent_transfers_card") {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                visibleTransfers.forEachIndexed { index, activity ->
                                    if (index > 0) {
                                        HorizontalDivider(
                                            color = MaterialTheme.colorScheme.outlineVariant,
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                        )
                                    }
                                    ActivityFeedRow(activity = activity, nowMs = nowMs)
                                }
                            }
                        }
                    }
                }
            }

            // 4. Full Hub & Device Timeline History
            if (ActivityDetailSection.HISTORY in visibleSections) {
                item(key = "timeline_header") {
                    val subtitle = if (!isDetailView && timeline.size > ACTIVITY_SUMMARY_PREVIEW_LIMIT) {
                        "Latest ${visibleTimeline.size} of ${timeline.size}"
                    } else {
                        "${timeline.size} event${if (timeline.size == 1) "" else "s"}"
                    }
                    SectionLabelRow(
                        title = "HUB & DEVICE HISTORY",
                        subtitle = subtitle,
                        onViewAll = if (!isDetailView) {
                            { onOpenDetailSection(ActivityDetailSection.HISTORY) }
                        } else {
                            null
                        },
                        viewAllTag = "view_all_history",
                    )
                }
                if (visibleTimeline.isEmpty()) {
                    item(key = "timeline_empty") {
                        EmptySectionCard(
                            icon = Icons.Outlined.History,
                            title = "No history recorded",
                            subtitle = "Device connections, offline disconnects, folder changes, logins, and transfers are saved here.",
                        )
                    }
                } else {
                    item(key = "timeline_card") {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                visibleTimeline.forEachIndexed { idx, ev ->
                                    if (idx > 0) {
                                        HorizontalDivider(
                                            color = MaterialTheme.colorScheme.outlineVariant,
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                        )
                                    }
                                    TimelineEventRow(event = ev, nowMs = nowMs)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryBentoCard(
    label: String,
    value: String,
    subtext: String,
    accentColor: Color?,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 9.5.sp,
                    lineHeight = 12.sp,
                    letterSpacing = 0.2.sp,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 15.sp,
                    lineHeight = 19.sp,
                ),
                fontWeight = FontWeight.Bold,
                color = accentColor ?: MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtext,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ActivityFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    Surface(
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Tab, onClick = onClick)
            .testTag(testTag),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun SectionLabelRow(
    title: String,
    subtitle: String,
    onViewAll: (() -> Unit)? = null,
    viewAllTag: String = "",
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onViewAll != null) {
            TextButton(
                onClick = onViewAll,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .then(if (viewAllTag.isNotEmpty()) Modifier.testTag(viewAllTag) else Modifier),
            ) {
                Text(
                    text = stringResource(R.string.activity_view_all),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun EmptySectionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(30.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeviceTelemetryCard(
    device: DeviceTabSnapshot,
    nowMs: Long,
    maxDeviceBytes: Long,
    phoneUploadBytes: Long,
    expanded: Boolean,
    deviceEvents: List<DeviceTimelineEvent>,
    onToggleExpand: () -> Unit,
    onSendFiles: (targetPath: String) -> Unit = {},
) {
    val context = LocalContext.current
    val isDark = LocalServyDarkTheme.current
    val liveColor = if (isDark) SteelLiveLight else SteelLive
    val liveBg = if (isDark) SteelLiveDarkContainer else SteelLiveContainer
    val isPhone = device.id == DeviceHubRegistry.PHONE_DEVICE_ID

    val deviceIcon = when {
        isPhone -> Icons.Outlined.Smartphone
        device.userAgentHint.contains("Android", ignoreCase = true) ||
            device.userAgentHint.contains("iPhone", ignoreCase = true) -> Icons.Outlined.Smartphone
        device.userAgentHint.contains("Windows", ignoreCase = true) ||
            device.userAgentHint.contains("macOS", ignoreCase = true) ||
            device.userAgentHint.contains("Linux", ignoreCase = true) ||
            device.userAgentHint.contains("ChromeOS", ignoreCase = true) -> Icons.Outlined.LaptopMac
        else -> Icons.Outlined.Devices
    }

    val activeOrLastFolders = if (device.online) device.roots else device.lastRoots
    val writableFolders = if (!isPhone && device.online) device.writableRoots else emptyList()
    var showDestinationPicker by remember(device.id) { mutableStateOf(false) }

    if (showDestinationPicker && writableFolders.size > 1) {
        AlertDialog(
            onDismissRequest = { showDestinationPicker = false },
            title = {
                Text(
                    text = stringResource(R.string.device_pick_folder_title),
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.device_pick_folder_subtitle, device.name),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    writableFolders.forEach { folderName ->
                        Surface(
                            onClick = {
                                showDestinationPicker = false
                                onSendFiles("/$folderName")
                            },
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("pick_dest_${device.id}_$folderName"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Folder,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = folderName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showDestinationPicker = false },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    val shareFraction = if (maxDeviceBytes > 0L && device.totalBytesShared > 0L) {
        (device.totalBytesShared.toFloat() / maxDeviceBytes.toFloat()).coerceIn(0.04f, 1f)
    } else {
        0f
    }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (device.online) liveColor.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("device_card_${device.id}"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = if (device.online) liveBg else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.size(44.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = deviceIcon,
                                contentDescription = null,
                                tint = if (device.online) liveColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = device.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Surface(
                                shape = CircleShape,
                                color = if (device.online) liveBg else MaterialTheme.colorScheme.surfaceContainer,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(if (device.online) liveColor else MaterialTheme.colorScheme.outline),
                                    )
                                    Text(
                                        text = if (device.online) "ONLINE" else "OFFLINE",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (device.online) liveColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }

                        val metaLine = buildString {
                            val label = if (isPhone) "Central Hub" else device.userAgentHint.ifBlank { "Remote Browser Host" }
                            append(label)
                            if (device.lastHostIp.isNotBlank()) {
                                append(" · ")
                                append(device.lastHostIp)
                            }
                        }
                        Text(
                            text = metaLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Icon(
                        imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = if (expanded) "Collapse device details" else "Expand device details",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Shared volume + timing metrics
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val sharedSummary = buildString {
                        append("Shared ${Formatter.formatShortFileSize(context, device.totalBytesShared)}")
                        if (phoneUploadBytes > 0L) {
                            append(" · ↑${Formatter.formatShortFileSize(context, phoneUploadBytes)}")
                        }
                        append(" · ${device.totalTransfersCount} transfers")
                    }
                    Text(
                        text = sharedSummary,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    val timeStatus = if (device.online && device.connectedAtMs > 0L) {
                        "Up ${formatElapsedClock(nowMs - device.connectedAtMs)}"
                    } else if (device.lastSeenAtMs > 0L) {
                        formatRelativeAgo(device.lastSeenAtMs, nowMs)
                    } else {
                        "Never online"
                    }
                    Text(
                        text = timeStatus,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (device.online) liveColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Visual share ratio bar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer),
                ) {
                    if (shareFraction > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(shareFraction)
                                .height(5.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (device.online) liveColor else MaterialTheme.colorScheme.tertiary),
                        )
                    }
                }

                // Shared folders pills
                if (activeOrLastFolders.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (!device.online) {
                            Text(
                                text = "Last shared:",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.align(Alignment.CenterVertically),
                            )
                        }
                        activeOrLastFolders.take(6).forEach { folderName ->
                            Surface(
                                shape = MaterialTheme.shapes.extraSmall,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Folder,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = folderName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        if (activeOrLastFolders.size > 6) {
                            Text(
                                text = "+${activeOrLastFolders.size - 6} more",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.align(Alignment.CenterVertically),
                            )
                        }
                    }
                } else {
                    Text(
                        text = if (device.online) "Online · no folders currently selected" else "No folders shared yet",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (writableFolders.isNotEmpty()) {
                    FilledTonalButton(
                        onClick = {
                            if (writableFolders.size == 1) {
                                onSendFiles("/${writableFolders.first()}")
                            } else {
                                showDestinationPicker = true
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("send_to_device_${device.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.UploadFile,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${stringResource(R.string.device_send_files)} to ${device.name}",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Expanded Device Inspector & History
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    DetailKeyValueRow("Device ID", device.id)
                    DetailKeyValueRow("Role", if (isPhone) "Primary Android Hub Host" else "Browser / Remote Device Tab")
                    if (device.userAgentHint.isNotBlank()) {
                        DetailKeyValueRow("Platform", device.userAgentHint)
                    }
                    if (device.lastHostIp.isNotBlank()) {
                        DetailKeyValueRow(if (isPhone) "Endpoint" else "Last Host IP", device.lastHostIp)
                    }
                    DetailKeyValueRow("Registered", formatAbsoluteTimestamp(device.createdAtMs))
                    DetailKeyValueRow("Last Seen", if (device.online) "Active now" else formatAbsoluteTimestamp(device.lastSeenAtMs))
                    DetailKeyValueRow("Online Sessions", "${device.sessionCount}")
                    DetailKeyValueRow("Cumulative Online Time", formatLongDuration(device.totalOnlineMs))
                    DetailKeyValueRow(
                        "Total Data Shared",
                        "${Formatter.formatShortFileSize(context, device.totalBytesShared)} (${device.totalTransfersCount} transfers)",
                    )
                    if (phoneUploadBytes > 0L) {
                        DetailKeyValueRow("Uploads Received", Formatter.formatShortFileSize(context, phoneUploadBytes))
                    }

                    if (deviceEvents.isNotEmpty()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text(
                            text = "RECENT HISTORY ON ${device.name.uppercase(Locale.US)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        deviceEvents.forEach { ev ->
                            TimelineEventRow(event = ev, nowMs = nowMs, compact = true)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailKeyValueRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 12.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ViewerPeerRow(
    peer: ClientPeerSnapshot,
    nowMs: Long,
) {
    val context = LocalContext.current
    val isDark = LocalServyDarkTheme.current
    val liveColor = if (isDark) SteelLiveLight else SteelLive
    val liveBg = if (isDark) SteelLiveDarkContainer else SteelLiveContainer
    val isLive = peer.activeSockets > 0

    val peerIcon = when {
        peer.clientLabel.contains("Android", ignoreCase = true) ||
            peer.clientLabel.contains("iPhone", ignoreCase = true) -> Icons.Outlined.Smartphone
        peer.clientLabel.contains("Windows", ignoreCase = true) ||
            peer.clientLabel.contains("macOS", ignoreCase = true) ||
            peer.clientLabel.contains("Linux", ignoreCase = true) ||
            peer.clientLabel.contains("ChromeOS", ignoreCase = true) -> Icons.Outlined.LaptopMac
        else -> Icons.Outlined.Devices
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = MaterialTheme.shapes.small,
            color = if (isLive) liveBg else MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.size(38.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = peerIcon,
                    contentDescription = null,
                    tint = if (isLive) liveColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = peer.clientLabel.ifBlank { "Browser Client" },
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isLive) {
                    Surface(shape = CircleShape, color = liveBg) {
                        Text(
                            text = "LIVE · ${peer.activeSockets}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = liveColor,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
                if (peer.authenticated) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = "AUTH",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            val trafficLine = buildString {
                append(peer.ip)
                if (peer.bytesDownloaded > 0L) {
                    append(" · ↓")
                    append(Formatter.formatShortFileSize(context, peer.bytesDownloaded))
                }
                if (peer.bytesUploaded > 0L) {
                    append(" · ↑")
                    append(Formatter.formatShortFileSize(context, peer.bytesUploaded))
                }
                if (peer.transferCount > 0L) {
                    append(" · ${peer.transferCount} ops")
                }
            }
            Text(
                text = trafficLine,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            val lastDetail = buildString {
                if (peer.lastAction.isNotBlank()) {
                    append(peer.lastAction)
                    if (peer.lastFileName.isNotBlank()) {
                        append(": ")
                        append(peer.lastFileName)
                    }
                    append(" · ")
                }
                append(formatRelativeAgo(peer.lastSeenAtMs, nowMs))
            }
            Text(
                text = lastDetail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ActivityFeedRow(
    activity: TransferActivity,
    nowMs: Long,
) {
    val context = LocalContext.current
    val icon = when (activity.action.lowercase(Locale.US)) {
        "upload" -> Icons.Outlined.UploadFile
        "stream" -> Icons.Outlined.PlayCircleOutline
        "download", "download zip" -> Icons.Outlined.Download
        "new folder" -> Icons.Outlined.CreateNewFolder
        else -> Icons.Outlined.SwapVert
    }
    val targetLabel = activity.clientLabel.ifBlank { activity.clientIp }
    val timeAgo = formatRelativeAgo(activity.timestamp, nowMs)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = activity.fileName,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${activity.action} · ${activity.sourceDeviceName} → $targetLabel · $timeAgo",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (activity.bytes > 0L) {
            Text(
                text = Formatter.formatShortFileSize(context, activity.bytes),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TimelineEventRow(
    event: DeviceTimelineEvent,
    nowMs: Long,
    compact: Boolean = false,
) {
    val context = LocalContext.current
    val isDark = LocalServyDarkTheme.current
    val liveColor = if (isDark) SteelLiveLight else SteelLive

    val (icon, tint) = when (event.category) {
        "HUB_STARTED", "DEVICE_ONLINE" -> Icons.Outlined.PowerSettingsNew to liveColor
        "HUB_STOPPED", "DEVICE_OFFLINE" -> Icons.Outlined.PowerSettingsNew to MaterialTheme.colorScheme.onSurfaceVariant
        "DEVICE_REGISTERED" -> Icons.Outlined.AddCircleOutline to MaterialTheme.colorScheme.tertiary
        "DEVICE_RENAMED" -> Icons.Outlined.Edit to MaterialTheme.colorScheme.primary
        "DEVICE_REMOVED" -> Icons.Outlined.DeleteOutline to SteelAlert
        "ROOTS_UPDATED" -> Icons.Outlined.Folder to MaterialTheme.colorScheme.primary
        "CLIENT_AUTH" -> Icons.Outlined.VerifiedUser to liveColor
        "CLIENT_REVOKED" -> Icons.Outlined.LockOpen to SteelAlert
        "TRANSFER_UPLOAD" -> Icons.Outlined.UploadFile to MaterialTheme.colorScheme.primary
        "TRANSFER_STREAM" -> Icons.Outlined.PlayCircleOutline to MaterialTheme.colorScheme.primary
        "TRANSFER_DOWNLOAD" -> Icons.Outlined.Download to MaterialTheme.colorScheme.primary
        else -> Icons.Outlined.History to MaterialTheme.colorScheme.onSurfaceVariant
    }

    val horizontalPad = if (compact) 4.dp else 16.dp
    val verticalPad = if (compact) 6.dp else 12.dp

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPad, vertical = verticalPad),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(if (compact) 17.dp else 20.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = event.title,
                style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val detailText = buildString {
                if (event.subtitle.isNotBlank()) {
                    append(event.subtitle)
                    append(" · ")
                }
                append(formatRelativeAgo(event.timestampMs, nowMs))
            }
            Text(
                text = detailText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (event.bytes > 0L) {
            Text(
                text = Formatter.formatShortFileSize(context, event.bytes),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun formatElapsedClock(durationMs: Long): String {
    val totalSec = (durationMs.coerceAtLeast(0L)) / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        String.format(Locale.US, "%dh %02dm", h, m)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}

private fun formatLongDuration(durationMs: Long): String {
    if (durationMs < 1_000L) return "< 1s"
    val totalSec = durationMs / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return when {
        h > 0L -> "${h}h ${m}m"
        m > 0L -> "${m}m ${s}s"
        else -> "${s}s"
    }
}

private fun formatRelativeAgo(timestampMs: Long, nowMs: Long): String {
    if (timestampMs <= 0L) return "Unknown"
    val diff = (nowMs - timestampMs).coerceAtLeast(0L)
    if (diff < 60_000L) return "Just now"
    return DateUtils.getRelativeTimeSpanString(
        timestampMs,
        nowMs,
        DateUtils.MINUTE_IN_MILLIS,
        DateUtils.FORMAT_ABBREV_RELATIVE,
    ).toString()
}

private fun formatAbsoluteTimestamp(timestampMs: Long): String {
    if (timestampMs <= 0L) return "Never"
    val fmt = SimpleDateFormat("MMM d, h:mm a", Locale.getDefault())
    return fmt.format(Date(timestampMs))
}
