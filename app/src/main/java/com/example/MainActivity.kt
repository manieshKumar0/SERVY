package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import android.app.Activity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.service.ServerStatus
import com.example.storage.EntryItem
import com.example.ui.ActivityDetailSection
import com.example.ui.ActivityScreen
import com.example.ui.AppTab
import com.example.ui.FileBrowserScreen
import com.example.ui.HomeScreen
import com.example.ui.MainUiState
import com.example.ui.MainViewModel
import com.example.ui.SettingsScreen
import com.example.ui.components.ServyWordmarkLogo
import com.example.ui.remote.RemoteHubScreen
import com.example.ui.theme.PlayfairDisplayFamily
import com.example.ui.theme.SteelDropTheme
import com.example.ui.theme.SteelLive
import com.example.ui.theme.SteelLiveContainer
import com.example.ui.theme.SteelLiveDarkContainer
import com.example.ui.theme.SteelLiveLight
import kotlinx.coroutines.launch

private data class NavTabSpec(
    val tab: AppTab,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

private val NAV_TABS = listOf(
    NavTabSpec(AppTab.HOME, R.string.nav_home, Icons.Filled.Home, Icons.Outlined.Home, "nav_tab_home"),
    NavTabSpec(AppTab.FILES, R.string.nav_files, Icons.Filled.Folder, Icons.Outlined.Folder, "nav_tab_files"),
    NavTabSpec(AppTab.ACTIVITY, R.string.nav_activity, Icons.Filled.SwapVert, Icons.Outlined.SwapVert, "nav_tab_activity"),
    NavTabSpec(AppTab.SETTINGS, R.string.nav_settings, Icons.Filled.Settings, Icons.Outlined.Settings, "nav_tab_settings"),
)

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.monitorNetworkWhileForeground()
            }
        }
        setContent {
            val context = LocalContext.current
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val remoteHubState by viewModel.remoteHubState.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val isDarkTheme = when (uiState.settings.themeMode) {
                "dark" -> true
                "light" -> false
                else -> systemDark
            }
            val view = LocalView.current
            if (!view.isInEditMode) {
                SideEffect {
                    val window = (view.context as? Activity)?.window
                    if (window != null) {
                        val ctrl = WindowCompat.getInsetsController(window, view)
                        ctrl.isAppearanceLightStatusBars = !isDarkTheme
                        ctrl.isAppearanceLightNavigationBars = !isDarkTheme
                    }
                }
            }

            SteelDropTheme(darkTheme = isDarkTheme) {
                val snackbarHostState = remember { SnackbarHostState() }

                val folderPickerLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocumentTree(),
                ) { uri ->
                    if (uri != null) {
                        viewModel.shareFolderAtCurrentPath(uri)
                    }
                }

                val shareFilesLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenMultipleDocuments(),
                ) { uris ->
                    if (uris.isNotEmpty()) {
                        viewModel.shareFilesAtCurrentPath(uris)
                    }
                }

                var pendingSendTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
                val sendToDeviceLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenMultipleDocuments(),
                ) { uris ->
                    val target = pendingSendTarget
                    pendingSendTarget = null
                    if (target != null && uris.isNotEmpty()) {
                        viewModel.sendFilesToDevice(target.first, target.second, uris)
                    }
                }

                val notificationPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                ) {
                    viewModel.refreshBackgroundHealth()
                    viewModel.toggleServer()
                }

                LaunchedEffect(Unit) {
                    viewModel.refreshStatus(userTriggered = false)
                    viewModel.snackbarEvents.collect { msg ->
                        snackbarHostState.showSnackbar(msg)
                    }
                }

                BackHandler(enabled = uiState.selectedTab != AppTab.HOME) {
                    if (uiState.selectedTab == AppTab.FILES) {
                        viewModel.navigateBrowserBack()
                    } else if (uiState.selectedTab == AppTab.ACTIVITY && uiState.activityDetailSection != null) {
                        viewModel.closeActivityDetail()
                    } else {
                        viewModel.selectTab(AppTab.HOME)
                    }
                }

                val onToggleServerAction = {
                    val isStopped = uiState.server.status == ServerStatus.STOPPED ||
                        uiState.server.status == ServerStatus.ERROR
                    if (isStopped && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS,
                        ) == PackageManager.PERMISSION_GRANTED
                        if (!granted) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            viewModel.toggleServer()
                        }
                    } else {
                        viewModel.toggleServer()
                    }
                }

                if (remoteHubState.isOpen) {
                    val rc = viewModel.remoteController
                    RemoteHubScreen(
                        uiState = remoteHubState,
                        snackbarHostState = snackbarHostState,
                        onBack = { rc.closeNearbyHub() },
                        onRefreshDiscovery = { rc.refreshDiscovery() },
                        onPauseDiscovery = { rc.pauseDiscovery() },
                        onResumeDiscovery = { rc.resumeDiscoveryIfNeeded() },
                        onConnectDiscovered = { rc.connectToDiscoveredPeer(it) },
                        onConnectSavedPeer = { rc.connectToSavedPeer(it) },
                        onRenameSavedPeer = { id, name -> rc.renameSavedPeer(id, name) },
                        onRemoveSavedPeer = { id -> rc.removeSavedPeer(id) },
                        onConnectManual = { rc.connectManually(it) },
                        onAcceptTls = { rc.acceptTlsPrompt() },
                        onDismissTls = { rc.dismissTlsPrompt() },
                        onSubmitPin = { rc.submitPin(it) },
                        onDismissPin = { rc.dismissPinPrompt() },
                        onDisconnect = { rc.disconnectSession(keepOpen = true) },
                        onSelectDevice = { rc.selectRemoteDevice(it) },
                        onOpenPath = { rc.openRemotePath(it) },
                        onNavigateUpOrBack = { rc.navigateRemoteUpOrBack() },
                        onFilterChange = { rc.setFilterKind(it) },
                        onSearchChange = { rc.setSearchQuery(it) },
                        onRefreshDirectory = { rc.refreshRemoteDirectory() },
                        onDownloadToUri = { entry, uri -> rc.downloadRemoteFileToUri(entry, uri) },
                        onUploadUris = { uris -> rc.uploadLocalFiles(uris) },
                        onCreateFolder = { name -> rc.createRemoteFolder(name) },
                        onTogglePauseTransfer = { rc.togglePauseActiveTransfer() },
                        onCancelTransfer = { rc.cancelActiveTransfer() },
                        onPlayEntry = { entry -> rc.openMediaPlayer(entry) },
                        onPlayContinueWatching = { item -> rc.openContinueWatchingItem(item) },
                        onClearContinueWatching = { item -> rc.clearContinueWatchingItem(item) },
                        onClosePlayer = { rc.releaseActivePlayer() },
                        onSavePlaybackProgress = { devId, path, size, fileName, posSec, durSec ->
                            rc.saveRemotePlaybackProgress(devId, path, size, fileName, posSec, durSec)
                        },
                    )
                } else {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val useRail = maxWidth >= 600.dp

                    if (useRail) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            NavigationRail(
                                containerColor = MaterialTheme.colorScheme.surface,
                                modifier = Modifier.fillMaxHeight(),
                            ) {
                                NAV_TABS.forEach { spec ->
                                    val selected = uiState.selectedTab == spec.tab
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { viewModel.selectTab(spec.tab) },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) spec.selectedIcon else spec.unselectedIcon,
                                                contentDescription = stringResource(spec.labelRes),
                                            )
                                        },
                                        label = { Text(stringResource(spec.labelRes)) },
                                        colors = NavigationRailItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                                            selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                            indicatorColor = MaterialTheme.colorScheme.primary,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        ),
                                        modifier = Modifier.testTag(spec.testTag),
                                    )
                                }
                            }
                            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Scaffold(
                                containerColor = MaterialTheme.colorScheme.background,
                                contentWindowInsets = WindowInsets.safeDrawing,
                                snackbarHost = { SnackbarHost(snackbarHostState) },
                                topBar = {
                                    ServyTopBar(
                                        selectedTab = uiState.selectedTab,
                                        isDarkTheme = isDarkTheme,
                                        isRunning = uiState.server.status == ServerStatus.RUNNING,
                                        encrypted = uiState.server.encrypted,
                                        canNavigateBackInFiles = uiState.browser.currentPath != "/",
                                        isActivityDetailOpen = uiState.activityDetailSection != null,
                                        hasActivities = uiState.server.recentActivities.isNotEmpty() ||
                                            uiState.server.hubTelemetry.timeline.isNotEmpty() ||
                                            uiState.server.hubTelemetry.clients.isNotEmpty(),
                                        onFilesBack = { viewModel.navigateBrowserBack() },
                                        onActivityBack = { viewModel.closeActivityDetail() },
                                        onShareFolderInFiles = { folderPickerLauncher.launch(null) },
                                        onShareFilesInFiles = { shareFilesLauncher.launch(arrayOf("*/*")) },
                                        onClearActivity = { viewModel.clearActivities() },
                                        applyStatusBarsPadding = false,
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            ) { innerPadding ->
                                TabContent(
                                    uiState = uiState,
                                    snackbarHostState = snackbarHostState,
                                    onToggleServer = onToggleServerAction,
                                    onRefreshNetwork = { viewModel.refreshStatus(userTriggered = true) },
                                    onSelectAddress = { viewModel.selectAddress(it) },
                                    onRotateQr = { viewModel.rotateQrToken() },
                                    onRevokeSessions = { viewModel.revokeSessions() },
                                    onRemoveSafFolder = { viewModel.removeSafFolder(it) },
                                    onToggleQuickShare = { viewModel.setIncludeQuickShare(it) },
                                    onSetEncryptionEnabled = { viewModel.setEncryptionEnabled(it) },
                                    onOpenFiles = { viewModel.openFileBrowser(it) },
                                    onOpenNearbyServy = { viewModel.remoteController.openNearbyHub() },
                                    onOpenBrowserPath = { viewModel.openBrowserPath(it) },
                                    onRefreshFiles = { viewModel.refreshFileBrowser() },
                                    onUnshareItem = { viewModel.unshareItemInBrowser(it) },
                                    onDismissBrowserMessage = { viewModel.clearBrowserMessage() },
                                    onOpenActivityDetail = { viewModel.openActivityDetail(it) },
                                    onSendFilesToDevice = { devId, targetPath ->
                                        pendingSendTarget = devId to targetPath
                                        sendToDeviceLauncher.launch(arrayOf("*/*"))
                                    },
                                    onThemeModeChange = { viewModel.setThemeMode(it) },
                                    onBandwidthCapChange = { viewModel.setBandwidthCapMbps(it) },
                                    onSaveSettings = { port, rotatePort, encrypted, pinEnabled, pin, includeQs, readOnly, capMbps ->
                                        viewModel.updateSettings(port, rotatePort, encrypted, pinEnabled, pin, includeQs, readOnly, capMbps)
                                    },
                                    modifier = Modifier.padding(innerPadding),
                                )
                            }
                        }
                    } else {
                        Scaffold(
                            containerColor = MaterialTheme.colorScheme.background,
                            contentWindowInsets = WindowInsets.safeDrawing,
                            snackbarHost = { SnackbarHost(snackbarHostState) },
                            topBar = {
                                ServyTopBar(
                                    selectedTab = uiState.selectedTab,
                                    isDarkTheme = isDarkTheme,
                                    isRunning = uiState.server.status == ServerStatus.RUNNING,
                                    encrypted = uiState.server.encrypted,
                                    canNavigateBackInFiles = uiState.browser.currentPath != "/",
                                    isActivityDetailOpen = uiState.activityDetailSection != null,
                                    hasActivities = uiState.server.recentActivities.isNotEmpty() ||
                                        uiState.server.hubTelemetry.timeline.isNotEmpty() ||
                                        uiState.server.hubTelemetry.clients.isNotEmpty(),
                                    onFilesBack = { viewModel.navigateBrowserBack() },
                                    onActivityBack = { viewModel.closeActivityDetail() },
                                    onShareFolderInFiles = { folderPickerLauncher.launch(null) },
                                    onShareFilesInFiles = { shareFilesLauncher.launch(arrayOf("*/*")) },
                                    onClearActivity = { viewModel.clearActivities() },
                                    applyStatusBarsPadding = true,
                                )
                            },
                            bottomBar = {
                                Column {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    NavigationBar(
                                        containerColor = MaterialTheme.colorScheme.surface,
                                        tonalElevation = 0.dp,
                                    ) {
                                        NAV_TABS.forEach { spec ->
                                            val selected = uiState.selectedTab == spec.tab
                                            NavigationBarItem(
                                                selected = selected,
                                                onClick = { viewModel.selectTab(spec.tab) },
                                                icon = {
                                                    Icon(
                                                        imageVector = if (selected) spec.selectedIcon else spec.unselectedIcon,
                                                        contentDescription = stringResource(spec.labelRes),
                                                    )
                                                },
                                                label = {
                                                    Text(
                                                        text = stringResource(spec.labelRes),
                                                        maxLines = 1,
                                                    )
                                                },
                                                colors = NavigationBarItemDefaults.colors(
                                                    selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                                                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                                    indicatorColor = MaterialTheme.colorScheme.primary,
                                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                ),
                                                modifier = Modifier.testTag(spec.testTag),
                                            )
                                        }
                                    }
                                }
                            },
                        ) { innerPadding ->
                            TabContent(
                                uiState = uiState,
                                snackbarHostState = snackbarHostState,
                                onToggleServer = onToggleServerAction,
                                onRefreshNetwork = { viewModel.refreshStatus(userTriggered = true) },
                                onSelectAddress = { viewModel.selectAddress(it) },
                                onRotateQr = { viewModel.rotateQrToken() },
                                onRevokeSessions = { viewModel.revokeSessions() },
                                onRemoveSafFolder = { viewModel.removeSafFolder(it) },
                                onToggleQuickShare = { viewModel.setIncludeQuickShare(it) },
                                onSetEncryptionEnabled = { viewModel.setEncryptionEnabled(it) },
                                onOpenFiles = { viewModel.openFileBrowser(it) },
                                onOpenNearbyServy = { viewModel.remoteController.openNearbyHub() },
                                onOpenBrowserPath = { viewModel.openBrowserPath(it) },
                                onRefreshFiles = { viewModel.refreshFileBrowser() },
                                onUnshareItem = { viewModel.unshareItemInBrowser(it) },
                                onDismissBrowserMessage = { viewModel.clearBrowserMessage() },
                                onOpenActivityDetail = { viewModel.openActivityDetail(it) },
                                onSendFilesToDevice = { devId, targetPath ->
                                    pendingSendTarget = devId to targetPath
                                    sendToDeviceLauncher.launch(arrayOf("*/*"))
                                },
                                onThemeModeChange = { viewModel.setThemeMode(it) },
                                onBandwidthCapChange = { viewModel.setBandwidthCapMbps(it) },
                                onSaveSettings = { port, rotatePort, encrypted, pinEnabled, pin, includeQs, readOnly, capMbps ->
                                    viewModel.updateSettings(port, rotatePort, encrypted, pinEnabled, pin, includeQs, readOnly, capMbps)
                                },
                                modifier = Modifier.padding(innerPadding),
                            )
                        }
                    }
                }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshStatus()
    }
}

@Composable
private fun ServyTopBar(
    selectedTab: AppTab,
    isDarkTheme: Boolean,
    isRunning: Boolean,
    encrypted: Boolean,
    canNavigateBackInFiles: Boolean,
    isActivityDetailOpen: Boolean,
    hasActivities: Boolean,
    onFilesBack: () -> Unit,
    onActivityBack: () -> Unit,
    onShareFolderInFiles: () -> Unit,
    onShareFilesInFiles: () -> Unit,
    onClearActivity: () -> Unit,
    applyStatusBarsPadding: Boolean,
) {
    val liveColor = if (isDarkTheme) SteelLiveLight else SteelLive
    val liveBg = if (isDarkTheme) SteelLiveDarkContainer else SteelLiveContainer

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (applyStatusBarsPadding) Modifier.statusBarsPadding() else Modifier),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (selectedTab == AppTab.HOME) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    ServyWordmarkLogo(
                        height = 24.dp,
                        modifier = Modifier.testTag("servy_brand_header"),
                    )

                    Surface(
                        shape = CircleShape,
                        color = if (isRunning) liveBg else MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (isRunning) liveColor else MaterialTheme.colorScheme.outline),
                            )
                            Icon(
                                imageVector = if (encrypted) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                                contentDescription = null,
                                tint = if (isRunning) liveColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = if (isRunning) "LIVE" else if (encrypted) "TLS" else "HTTP",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isRunning) liveColor else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                val centerTitle = when {
                    selectedTab == AppTab.FILES -> stringResource(R.string.nav_files)
                    selectedTab == AppTab.ACTIVITY && isActivityDetailOpen -> stringResource(R.string.activity_all_title)
                    selectedTab == AppTab.ACTIVITY -> stringResource(R.string.nav_activity)
                    selectedTab == AppTab.SETTINGS -> stringResource(R.string.nav_settings)
                    else -> ""
                }
                val centerTag = when {
                    selectedTab == AppTab.FILES -> "tab_header_files"
                    selectedTab == AppTab.ACTIVITY && isActivityDetailOpen -> "tab_header_activity_all"
                    selectedTab == AppTab.ACTIVITY -> "tab_header_activity"
                    selectedTab == AppTab.SETTINGS -> "tab_header_settings"
                    else -> "tab_header_home"
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    if (selectedTab == AppTab.FILES && canNavigateBackInFiles) {
                        IconButton(
                            onClick = onFilesBack,
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .minimumInteractiveComponentSize()
                                .testTag("browser_back_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = stringResource(R.string.cd_back),
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    } else if (selectedTab == AppTab.ACTIVITY && isActivityDetailOpen) {
                        IconButton(
                            onClick = onActivityBack,
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .minimumInteractiveComponentSize()
                                .testTag("activity_back_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = stringResource(R.string.cd_back),
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }

                    Text(
                        text = centerTitle,
                        fontFamily = PlayfairDisplayFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp,
                        lineHeight = 28.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .testTag(centerTag),
                    )

                    if (selectedTab == AppTab.FILES) {
                        Row(
                            modifier = Modifier.align(Alignment.CenterEnd),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                onClick = onShareFolderInFiles,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("browser_share_folder_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CreateNewFolder,
                                    contentDescription = stringResource(R.string.cd_share_folder),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(
                                onClick = onShareFilesInFiles,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("browser_share_file_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.UploadFile,
                                    contentDescription = stringResource(R.string.cd_share_file),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else if (selectedTab == AppTab.ACTIVITY && !isActivityDetailOpen && hasActivities) {
                        IconButton(
                            onClick = onClearActivity,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .minimumInteractiveComponentSize()
                                .testTag("clear_activity_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteSweep,
                                contentDescription = stringResource(R.string.cd_clear_activity),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun TabContent(
    uiState: MainUiState,
    snackbarHostState: SnackbarHostState,
    onToggleServer: () -> Unit,
    onRefreshNetwork: () -> Unit,
    onSelectAddress: (Int) -> Unit,
    onRotateQr: () -> Unit,
    onRevokeSessions: () -> Unit,
    onRemoveSafFolder: (String) -> Unit,
    onToggleQuickShare: (Boolean) -> Unit,
    onSetEncryptionEnabled: (Boolean) -> Unit,
    onOpenFiles: (com.example.ui.FolderSummary?) -> Unit,
    onOpenNearbyServy: () -> Unit,
    onOpenBrowserPath: (String) -> Unit,
    onRefreshFiles: () -> Unit,
    onUnshareItem: (EntryItem) -> Unit,
    onDismissBrowserMessage: () -> Unit,
    onOpenActivityDetail: (ActivityDetailSection) -> Unit,
    onSendFilesToDevice: (String, String) -> Unit,
    onThemeModeChange: (String) -> Unit,
    onBandwidthCapChange: (Int) -> Unit,
    onSaveSettings: (Int, Boolean, Boolean, Boolean, String, Boolean, Boolean, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (uiState.selectedTab) {
        AppTab.HOME -> HomeScreen(
            uiState = uiState,
            snackbarHostState = snackbarHostState,
            onToggleServer = onToggleServer,
            onRefreshNetwork = onRefreshNetwork,
            onSelectAddress = onSelectAddress,
            onRotateQr = onRotateQr,
            onRevokeSessions = onRevokeSessions,
            onRemoveSafFolder = onRemoveSafFolder,
            onToggleQuickShare = onToggleQuickShare,
            onSetEncryptionEnabled = onSetEncryptionEnabled,
            onOpenFiles = onOpenFiles,
            onOpenNearbyServy = onOpenNearbyServy,
            modifier = modifier,
        )

        AppTab.FILES -> FileBrowserScreen(
            browser = uiState.browser,
            snackbarHostState = snackbarHostState,
            onOpenPath = onOpenBrowserPath,
            onRefresh = onRefreshFiles,
            onUnshareItem = onUnshareItem,
            onDismissMessage = onDismissBrowserMessage,
            modifier = modifier,
        )

        AppTab.ACTIVITY -> ActivityScreen(
            server = uiState.server,
            selectedDetailSection = uiState.activityDetailSection,
            onOpenDetailSection = onOpenActivityDetail,
            onSelectDetailSection = onOpenActivityDetail,
            onSendFilesToDevice = onSendFilesToDevice,
            modifier = modifier,
        )

        AppTab.SETTINGS -> SettingsScreen(
            settings = uiState.settings,
            certFingerprint = uiState.server.certFingerprint,
            isIgnoringBatteryOptimizations = uiState.server.isIgnoringBatteryOptimizations,
            hasNotificationPermission = uiState.server.hasNotificationPermission,
            snackbarHostState = snackbarHostState,
            onThemeModeChange = onThemeModeChange,
            onBandwidthCapChange = onBandwidthCapChange,
            onSave = onSaveSettings,
            modifier = modifier,
        )
    }
}
