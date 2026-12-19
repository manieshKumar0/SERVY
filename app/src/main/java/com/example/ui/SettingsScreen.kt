package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Pin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.R
import com.example.data.AppSettings
import com.example.security.PasscodeSecurity
import com.example.ui.components.ServyAppIcon
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalServyDarkTheme
import com.example.ui.theme.PlayfairDisplayFamily
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    certFingerprint: String?,
    isIgnoringBatteryOptimizations: Boolean = true,
    hasNotificationPermission: Boolean = true,
    snackbarHostState: SnackbarHostState,
    onThemeModeChange: (String) -> Unit = {},
    onBandwidthCapChange: (Int) -> Unit = {},
    onSave: (
        port: Int,
        rotatePortOnStart: Boolean,
        encrypted: Boolean,
        passcodeEnabled: Boolean,
        passcode: String,
        includeQuickShare: Boolean,
        readOnlyMode: Boolean,
        bandwidthCapMbps: Int,
    ) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isDarkActive = LocalServyDarkTheme.current
    val currentRevealedPin = settings.passcodeDisplayMasked.orEmpty()
    var portText by remember(settings.port) { mutableStateOf(settings.port.toString()) }
    var rotatePortOnStart by remember(settings.rotatePortOnStart) { mutableStateOf(settings.rotatePortOnStart) }
    var encrypted by remember(settings.encryptionEnabled) { mutableStateOf(settings.encryptionEnabled) }
    var passcodeEnabled by remember(settings.passcodeEnabled) { mutableStateOf(settings.passcodeEnabled) }
    var passcodeInput by remember(settings.passcodeHash, currentRevealedPin) { mutableStateOf(currentRevealedPin) }
    var showCurrentPin by remember { mutableStateOf(false) }
    var readOnlyMode by remember(settings.readOnlyMode) { mutableStateOf(settings.readOnlyMode) }
    var includeQuickShare by remember(settings.includeQuickShare) { mutableStateOf(settings.includeQuickShare) }
    var bandwidthCapMbps by remember(settings.bandwidthCapMbps) { mutableStateOf(settings.bandwidthCapMbps.coerceIn(0, 500)) }

    val parsedPort = (portText.toIntOrNull() ?: settings.port).coerceIn(1024, 65535)
    val sanitizedPinInput = passcodeInput.filter { it.isDigit() || it.isLetter() }.take(32)
    val pinModified = if (currentRevealedPin.isNotEmpty()) {
        sanitizedPinInput != currentRevealedPin
    } else {
        sanitizedPinInput.isNotEmpty()
    }
    val pinToSave = if (pinModified) sanitizedPinInput else ""
    val passcodeValid = !passcodeEnabled ||
        (!pinModified && settings.hasPasscode) ||
        sanitizedPinInput.length >= 6
    val hasChanges = parsedPort != settings.port ||
        rotatePortOnStart != settings.rotatePortOnStart ||
        encrypted != settings.encryptionEnabled ||
        passcodeEnabled != settings.passcodeEnabled ||
        pinModified ||
        readOnlyMode != settings.readOnlyMode ||
        includeQuickShare != settings.includeQuickShare ||
        bandwidthCapMbps != settings.bandwidthCapMbps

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
                                            text = if (encrypted) {
                                                "TLS encryption active (protects PIN, cookies & files)"
                                            } else {
                                                "Warning: HTTP sends cookies & files in plaintext over Wi-Fi"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (encrypted) {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            } else {
                                                MaterialTheme.colorScheme.error
                                            },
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
                                        imageVector = Icons.Outlined.Security,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Column {
                                        Text(
                                            text = "Read-Only Mode",
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                        Text(
                                            text = "Block browser uploads & folder creation",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                Switch(
                                    checked = readOnlyMode,
                                    onCheckedChange = { readOnlyMode = it },
                                    modifier = Modifier.testTag("read_only_switch"),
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
                                            text = "Recommended · protects files even without QR link",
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
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = stringResource(R.string.pin_current_label),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    TextButton(
                                        onClick = {
                                            passcodeInput = PasscodeSecurity.generateRandomPin(6)
                                        },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("generate_pin_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Refresh,
                                            contentDescription = stringResource(R.string.cd_generate_pin),
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(" Generate")
                                    }
                                }

                                OutlinedTextField(
                                    value = passcodeInput,
                                    onValueChange = { next ->
                                        passcodeInput = next.filter { it.isDigit() || it.isLetter() }.take(32)
                                    },
                                    label = {
                                        Text(stringResource(R.string.pin_input_label))
                                    },
                                    placeholder = {
                                        Text("Enter at least 6 characters")
                                    },
                                    trailingIcon = {
                                        IconButton(
                                            onClick = { showCurrentPin = !showCurrentPin },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("toggle_reveal_pin_button"),
                                        ) {
                                            Icon(
                                                imageVector = if (showCurrentPin) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                                contentDescription = stringResource(R.string.cd_toggle_pin_visibility),
                                            )
                                        }
                                    },
                                    visualTransformation = if (showCurrentPin) {
                                        VisualTransformation.None
                                    } else {
                                        PasswordVisualTransformation()
                                    },
                                    isError = !passcodeValid,
                                    supportingText = {
                                        Text(
                                            if (passcodeValid) {
                                                "Minimum 6 characters · salted PBKDF2 hash + brute-force lockout"
                                            } else {
                                                "Enter at least 6 digits or letters"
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

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("bandwidth_cap_section"),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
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
                                            imageVector = Icons.Outlined.Speed,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Column {
                                            Text(
                                                text = stringResource(R.string.bandwidth_cap_title),
                                                style = MaterialTheme.typography.titleMedium,
                                            )
                                            Text(
                                                text = stringResource(R.string.bandwidth_cap_subtitle),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = if (bandwidthCapMbps > 0) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainer
                                        },
                                    ) {
                                        Text(
                                            text = if (bandwidthCapMbps <= 0) {
                                                stringResource(R.string.bandwidth_cap_unlimited)
                                            } else {
                                                "$bandwidthCapMbps MB/s"
                                            },
                                            fontFamily = JetBrainsMonoFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (bandwidthCapMbps > 0) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier
                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                                .testTag("bandwidth_cap_value_label"),
                                        )
                                    }
                                }

                                val sliderValue = bandwidthCapMbps.coerceIn(0, 200).toFloat()
                                Slider(
                                    value = sliderValue,
                                    onValueChange = { raw ->
                                        val snapped = (kotlin.math.round(raw / 5f).toInt() * 5).coerceIn(0, 200)
                                        bandwidthCapMbps = snapped
                                    },
                                    onValueChangeFinished = {
                                        onBandwidthCapChange(bandwidthCapMbps)
                                    },
                                    valueRange = 0f..200f,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("bandwidth_cap_slider"),
                                )

                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    listOf(20 to "20 MB/s", 50 to "50 MB/s", 100 to "100 MB/s", 0 to "Unlimited").forEach { (preset, label) ->
                                        FilterChip(
                                            selected = bandwidthCapMbps == preset,
                                            onClick = {
                                                bandwidthCapMbps = preset
                                                onBandwidthCapChange(preset)
                                            },
                                            label = { Text(label) },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("bandwidth_preset_${preset}_chip"),
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            val batteryNeedsAttention = !isIgnoringBatteryOptimizations
                            val notifNeedsAttention = !hasNotificationPermission
                            val bgHint = stringResource(R.string.bg_tip_unrestricted)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("battery_background_row"),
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
                                        imageVector = if (batteryNeedsAttention) {
                                            Icons.Outlined.BatteryAlert
                                        } else {
                                            Icons.Outlined.BatteryChargingFull
                                        },
                                        contentDescription = null,
                                        tint = if (batteryNeedsAttention) {
                                            MaterialTheme.colorScheme.tertiary
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        },
                                    )
                                    Column {
                                        Text(
                                            text = "Background Battery",
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                        Text(
                                            text = if (batteryNeedsAttention) {
                                                "Battery optimized · tap Configure and select Unrestricted"
                                            } else {
                                                "Unrestricted · stays active across apps & lock screen"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (batteryNeedsAttention) {
                                                MaterialTheme.colorScheme.tertiary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        )
                                    }
                                }
                                TextButton(
                                    onClick = {
                                        DeviceSettingsNavigator.openAppBatterySettings(context)
                                        if (batteryNeedsAttention) {
                                            scope.launch { snackbarHostState.showSnackbar(bgHint) }
                                        }
                                    },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("battery_settings_button"),
                                ) {
                                    Text(if (batteryNeedsAttention) "Configure" else "Manage")
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("notification_settings_row"),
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
                                        imageVector = if (notifNeedsAttention) {
                                            Icons.Outlined.NotificationsOff
                                        } else {
                                            Icons.Outlined.NotificationsActive
                                        },
                                        contentDescription = null,
                                        tint = if (notifNeedsAttention) {
                                            MaterialTheme.colorScheme.tertiary
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        },
                                    )
                                    Column {
                                        Text(
                                            text = "Notifications",
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                        Text(
                                            text = if (notifNeedsAttention) {
                                                "Blocked · allow notifications so Android keeps server alive"
                                            } else {
                                                "Allowed · foreground server notification enabled"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (notifNeedsAttention) {
                                                MaterialTheme.colorScheme.tertiary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        )
                                    }
                                }
                                TextButton(
                                    onClick = {
                                        DeviceSettingsNavigator.openAppNotificationSettings(context)
                                        if (notifNeedsAttention) {
                                            scope.launch {
                                                snackbarHostState.showSnackbar("Turn on Allow notifications for Servy")
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("notification_settings_button"),
                                ) {
                                    Text(if (notifNeedsAttention) "Allow" else "Manage")
                                }
                            }

                            Button(
                                onClick = {
                                    onSave(
                                        parsedPort,
                                        rotatePortOnStart,
                                        encrypted,
                                        passcodeEnabled,
                                        pinToSave,
                                        includeQuickShare,
                                        readOnlyMode,
                                        bandwidthCapMbps,
                                    )
                                    showCurrentPin = false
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

            item(key = "about_section") {
                val logoCd = stringResource(R.string.cd_servy_logo)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.about_section_header),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.testTag("about_section_card"),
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
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                ServyAppIcon(
                                    size = 44.dp,
                                    modifier = Modifier.semantics { contentDescription = logoCd },
                                )
                                Text(
                                    text = stringResource(R.string.app_name),
                                    fontFamily = PlayfairDisplayFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 36.sp,
                                    lineHeight = 44.sp,
                                    letterSpacing = (-0.5).sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }

                            Text(
                                text = stringResource(R.string.about_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.about_version_label),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "v${BuildConfig.VERSION_NAME}",
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.testTag("about_version_value"),
                                )
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.VerifiedUser,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = stringResource(R.string.about_privacy_note),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
