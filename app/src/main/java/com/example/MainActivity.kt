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
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapVert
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
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.service.ServerStatus
import com.example.storage.EntryItem
import com.example.ui.ActivityScreen
import com.example.ui.AppTab
import com.example.ui.FileBrowserScreen
import com.example.ui.HomeScreen
import com.example.ui.MainUiState
import com.example.ui.MainViewModel
import com.example.ui.SettingsScreen
import com.example.ui.components.ServyWordmarkLogo
import com.example.ui.theme.SteelDropTheme
import com.example.ui.theme.SteelLive
import com.example.ui.theme.SteelLiveContainer
import com.example.ui.theme.SteelLiveDarkContainer
import com.example.ui.theme.SteelLiveLight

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
        setContent {
            val context = LocalContext.current
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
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
                var pickFolderForBrowserPath by remember { mutableStateOf(false) }

                val folderPickerLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocumentTree(),
                ) { uri ->
                    val intoBrowser = pickFolderForBrowserPath
                    pickFolderForBrowserPath = false
                    if (uri != null) {
                        if (intoBrowser) {
                            viewModel.shareFolderAtCurrentPath(uri)
                        } else {
                            viewModel.addSafFolder(uri)
                        }
                    }
                }

                val shareFilesLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenMultipleDocuments(),
                ) { uris ->
                    if (uris.isNotEmpty()) {
                        viewModel.shareFilesAtCurrentPath(uris)
                    }
                }

                val notificationPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                ) {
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
                                        hasActivities = uiState.server.recentActivities.isNotEmpty() ||
                                            uiState.server.hubTelemetry.timeline.isNotEmpty() ||
                                            uiState.server.hubTelemetry.clients.isNotEmpty(),
                                        onFilesBack = { viewModel.navigateBrowserBack() },
                                        onFilesRefresh = { viewModel.refreshFileBrowser() },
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
                                    onAddFolder = {
                                        pickFolderForBrowserPath = false
                                        folderPickerLauncher.launch(null)
                                    },
                                    onRemoveSafFolder = { viewModel.removeSafFolder(it) },
                                    onToggleQuickShare = { viewModel.setIncludeQuickShare(it) },
                                    onOpenFiles = { viewModel.openFileBrowser(it) },
                                    onBrowserBack = { viewModel.navigateBrowserBack() },
                                    onOpenBrowserPath = { viewModel.openBrowserPath(it) },
                                    onRefreshBrowser = { viewModel.refreshFileBrowser() },
                                    onShareFolderInBrowser = {
                                        pickFolderForBrowserPath = true
                                        folderPickerLauncher.launch(null)
                                    },
                                    onShareFilesInBrowser = { shareFilesLauncher.launch(arrayOf("*/*")) },
                                    onUnshareItem = { viewModel.unshareItemInBrowser(it) },
                                    onDismissBrowserMessage = { viewModel.clearBrowserMessage() },
                                    onClearActivity = { viewModel.clearActivities() },
                                    onThemeModeChange = { viewModel.setThemeMode(it) },
                                    onSaveSettings = { port, rotatePort, encrypted, pinEnabled, pin, includeQs, readOnly ->
                                        viewModel.updateSettings(port, rotatePort, encrypted, pinEnabled, pin, includeQs, readOnly)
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
                                    hasActivities = uiState.server.recentActivities.isNotEmpty() ||
                                        uiState.server.hubTelemetry.timeline.isNotEmpty() ||
                                        uiState.server.hubTelemetry.clients.isNotEmpty(),
                                    onFilesBack = { viewModel.navigateBrowserBack() },
                                    onFilesRefresh = { viewModel.refreshFileBrowser() },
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
                                onAddFolder = {
                                    pickFolderForBrowserPath = false
                                    folderPickerLauncher.launch(null)
                                },
                                onRemoveSafFolder = { viewModel.removeSafFolder(it) },
                                onToggleQuickShare = { viewModel.setIncludeQuickShare(it) },
                                onOpenFiles = { viewModel.openFileBrowser(it) },
                                onBrowserBack = { viewModel.navigateBrowserBack() },
                                onOpenBrowserPath = { viewModel.openBrowserPath(it) },
                                onRefreshBrowser = { viewModel.refreshFileBrowser() },
                                onShareFolderInBrowser = {
                                    pickFolderForBrowserPath = true
                                    folderPickerLauncher.launch(null)
                                },
                                onShareFilesInBrowser = { shareFilesLauncher.launch(arrayOf("*/*")) },
                                onUnshareItem = { viewModel.unshareItemInBrowser(it) },
                                onDismissBrowserMessage = { viewModel.clearBrowserMessage() },
                                onClearActivity = { viewModel.clearActivities() },
                                onThemeModeChange = { viewModel.setThemeMode(it) },
                                onSaveSettings = { port, rotatePort, encrypted, pinEnabled, pin, includeQs, readOnly ->
                                    viewModel.updateSettings(port, rotatePort, encrypted, pinEnabled, pin, includeQs, readOnly)
                                },
                                modifier = Modifier.padding(innerPadding),
                            )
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
    hasActivities: Boolean,
    onFilesBack: () -> Unit,
    onFilesRefresh: () -> Unit,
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
                        isDark = isDarkTheme,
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
                val centerTitle = when (selectedTab) {
                    AppTab.FILES -> stringResource(R.string.nav_files)
                    AppTab.ACTIVITY -> stringResource(R.string.nav_activity)
                    AppTab.SETTINGS -> stringResource(R.string.nav_settings)
                    AppTab.HOME -> ""
                }
                val centerTag = when (selectedTab) {
                    AppTab.FILES -> "tab_header_files"
                    AppTab.ACTIVITY -> "tab_header_activity"
                    AppTab.SETTINGS -> "tab_header_settings"
                    AppTab.HOME -> "tab_header_home"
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
                    }

                    Text(
                        text = centerTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .testTag(centerTag),
                    )

                    if (selectedTab == AppTab.FILES) {
                        IconButton(
                            onClick = onFilesRefresh,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .minimumInteractiveComponentSize()
                                .testTag("browser_refresh_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = stringResource(R.string.cd_refresh_files),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else if (selectedTab == AppTab.ACTIVITY && hasActivities) {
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
    onAddFolder: () -> Unit,
    onRemoveSafFolder: (String) -> Unit,
    onToggleQuickShare: (Boolean) -> Unit,
    onOpenFiles: (com.example.ui.FolderSummary?) -> Unit,
    onBrowserBack: () -> Unit,
    onOpenBrowserPath: (String) -> Unit,
    onRefreshBrowser: () -> Unit,
    onShareFolderInBrowser: () -> Unit,
    onShareFilesInBrowser: () -> Unit,
    onUnshareItem: (EntryItem) -> Unit,
    onDismissBrowserMessage: () -> Unit,
    onClearActivity: () -> Unit,
    onThemeModeChange: (String) -> Unit,
    onSaveSettings: (Int, Boolean, Boolean, Boolean, String, Boolean, Boolean) -> Unit,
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
            onAddFolder = onAddFolder,
            onRemoveSafFolder = onRemoveSafFolder,
            onToggleQuickShare = onToggleQuickShare,
            onOpenFiles = onOpenFiles,
            modifier = modifier,
        )

        AppTab.FILES -> FileBrowserScreen(
            browser = uiState.browser,
            snackbarHostState = snackbarHostState,
            onBack = onBrowserBack,
            onOpenPath = onOpenBrowserPath,
            onRefresh = onRefreshBrowser,
            onShareFolder = onShareFolderInBrowser,
            onShareFiles = onShareFilesInBrowser,
            onUnshareItem = onUnshareItem,
            onDismissMessage = onDismissBrowserMessage,
            modifier = modifier,
        )

        AppTab.ACTIVITY -> ActivityScreen(
            server = uiState.server,
            onClearActivity = onClearActivity,
            modifier = modifier,
        )

        AppTab.SETTINGS -> SettingsScreen(
            settings = uiState.settings,
            certFingerprint = uiState.server.certFingerprint,
            snackbarHostState = snackbarHostState,
            onThemeModeChange = onThemeModeChange,
            onSave = onSaveSettings,
            modifier = modifier,
        )
    }
}
