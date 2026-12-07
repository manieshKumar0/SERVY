package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Pin
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.AppSettings
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalServyDarkTheme
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    settings: AppSettings,
    certFingerprint: String?,
    snackbarHostState: SnackbarHostState,
    onThemeModeChange: (String) -> Unit = {},
    onSave: (
        port: Int,
        rotatePortOnStart: Boolean,
        encrypted: Boolean,
        passcodeEnabled: Boolean,
        passcode: String,
        includeQuickShare: Boolean,
    ) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val isDarkActive = LocalServyDarkTheme.current
    var portText by remember(settings.port) { mutableStateOf(settings.port.toString()) }
    var rotatePortOnStart by remember(settings.rotatePortOnStart) { mutableStateOf(settings.rotatePortOnStart) }
    var encrypted by remember(settings.encryptionEnabled) { mutableStateOf(settings.encryptionEnabled) }
    var passcodeEnabled by remember(settings.passcodeEnabled) { mutableStateOf(settings.passcodeEnabled) }
    var passcodeText by remember(settings.passcode) { mutableStateOf(settings.passcode) }
    var includeQuickShare by remember(settings.includeQuickShare) { mutableStateOf(settings.includeQuickShare) }

    val parsedPort = (portText.toIntOrNull() ?: settings.port).coerceIn(1024, 65535)
    val passcodeValid = !passcodeEnabled || passcodeText.trim().length >= 4
    val hasChanges = parsedPort != settings.port ||
        rotatePortOnStart != settings.rotatePortOnStart ||
        encrypted != settings.encryptionEnabled ||
        passcodeEnabled != settings.passcodeEnabled ||
        passcodeText != settings.passcode ||
        includeQuickShare != settings.includeQuickShare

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
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "APPEARANCE",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(
                                        imageVector = if (isDarkActive) Icons.Outlined.DarkMode else Icons.Outlined.LightMode,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Column {
                                        Text(
                                            text = "Dark Mode",
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                        Text(
                                            text = if (isDarkActive) "Dark steel surface active" else "Light steel surface active",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                Switch(
                                    checked = isDarkActive,
                                    onCheckedChange = { wantDark ->
                                        onThemeModeChange(if (wantDark) "dark" else "light")
                                    },
                                    modifier = Modifier.testTag("theme_dark_switch"),
                                )
                            }

                            val modes = listOf(
                                Triple("light", "Light", Icons.Outlined.LightMode),
                                Triple("dark", "Dark", Icons.Outlined.DarkMode),
                                Triple("system", "System", Icons.Outlined.BrightnessAuto),
                            )
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                modes.forEachIndexed { index, (key, label, icon) ->
                                    SegmentedButton(
                                        selected = settings.themeMode == key,
                                        onClick = { onThemeModeChange(key) },
                                        shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size),
                                        icon = {
                                            Icon(
                                                imageVector = icon,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        },
                                        label = { Text(label) },
                                        modifier = Modifier.testTag("theme_opt_$key"),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "SERVER & SECURITY",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Lock,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Column {
                                        Text(
                                            text = "Encrypted Transfers (HTTPS)",
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                        Text(
                                            text = "TLS encryption (turn OFF on 5 GHz hotspot for max speed)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                Switch(
                                    checked = encrypted,
                                    onCheckedChange = { next ->
                                        encrypted = next
                                        if (next && portText == "8080") portText = "8443"
                                        if (!next && portText == "8443") portText = "8080"
                                    },
                                    modifier = Modifier.testTag("encryption_switch"),
                                )
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Pin,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Column {
                                        Text(
                                            text = "Require Access PIN",
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                        Text(
                                            text = "Prompt browser for a passcode",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                Switch(
                                    checked = passcodeEnabled,
                                    onCheckedChange = { passcodeEnabled = it },
                                    modifier = Modifier.testTag("passcode_switch"),
                                )
                            }

                            if (passcodeEnabled) {
                                OutlinedTextField(
                                    value = passcodeText,
                                    onValueChange = { passcodeText = it.take(16) },
                                    label = { Text("Browser PIN") },
                                    isError = !passcodeValid,
                                    supportingText = {
                                        Text(
                                            if (passcodeValid) {
                                                "Minimum 4 characters · rate-limited after 5 failed tries"
                                            } else {
                                                "Use at least 4 digits or letters"
                                            }
                                        )
                                    },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("passcode_input"),
                                )
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Sync,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Column {
                                        Text(
                                            text = "Rotate Address on Start/Stop",
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                        Text(
                                            text = "Assign a fresh port & TLS keypair each time server restarts",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                Switch(
                                    checked = rotatePortOnStart,
                                    onCheckedChange = { rotatePortOnStart = it },
                                    modifier = Modifier.testTag("rotate_port_switch"),
                                )
                            }

                            OutlinedTextField(
                                value = portText,
                                onValueChange = { input ->
                                    portText = input.filter { it.isDigit() }.take(5)
                                },
                                enabled = !rotatePortOnStart,
                                label = { Text("Static Port (1024 – 65535)") },
                                supportingText = {
                                    Text(
                                        if (rotatePortOnStart) {
                                            "Auto-rotated port is active on every Start/Stop"
                                        } else {
                                            "Fixed listening port when rotation is turned off"
                                        }
                                    )
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("port_input"),
                            )

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.FolderSpecial,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Column {
                                        Text(
                                            text = "Built-in Quick Share",
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                        Text(
                                            text = "Include default workspace when sharing",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                Switch(
                                    checked = includeQuickShare,
                                    onCheckedChange = { includeQuickShare = it },
                                    modifier = Modifier.testTag("quick_share_switch"),
                                )
                            }

                            Button(
                                onClick = {
                                    onSave(
                                        parsedPort,
                                        rotatePortOnStart,
                                        encrypted,
                                        passcodeEnabled,
                                        passcodeText,
                                        includeQuickShare,
                                    )
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Settings saved")
                                    }
                                },
                                enabled = hasChanges && passcodeValid,
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("save_settings_button"),
                            ) {
                                Text("Apply Settings", style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                }
            }

            if (certFingerprint != null) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "CERTIFICATE",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "TLS SHA-256 FINGERPRINT",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = certFingerprint,
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
