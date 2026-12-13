package com.example.ui

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.example.R

internal data class SettingsTargetSpec(
    val action: String? = null,
    val packageName: String? = null,
    val className: String? = null,
    val packageUri: String? = null,
    val extras: Map<String, Any> = emptyMap(),
)

internal object DeviceSettingsNavigator {

    fun openHotspotSettings(context: Context): Boolean =
        launchFirst(context, hotspotSettingsSpecs())

    fun openWifiSettings(context: Context): Boolean =
        launchFirst(context, wifiSettingsSpecs())

    fun openAppNotificationSettings(context: Context): Boolean =
        launchFirst(
            context,
            notificationSettingsSpecs(
                packageName = context.packageName,
                uid = runCatching { context.applicationInfo.uid }.getOrDefault(0),
            ),
        )

    fun openAppBatterySettings(context: Context): Boolean =
        launchFirst(
            context,
            batterySettingsSpecs(
                packageName = context.packageName,
                appLabel = runCatching { context.getString(R.string.app_name) }.getOrDefault("Servy"),
            ),
        )

    internal fun hotspotSettingsSpecs(): List<SettingsTargetSpec> = listOf(
        SettingsTargetSpec(action = "android.settings.WIFI_AP_SETTINGS"),
        SettingsTargetSpec(action = "android.settings.TETHER_SETTINGS"),
        SettingsTargetSpec(
            packageName = "com.android.settings",
            className = "com.android.settings.Settings\$WifiApSettingsActivity",
        ),
        SettingsTargetSpec(
            packageName = "com.android.settings",
            className = "com.android.settings.Settings\$HotspotSettingsActivity",
        ),
        SettingsTargetSpec(
            packageName = "com.android.settings",
            className = "com.android.settings.Settings\$TetherSettingsActivity",
        ),
        SettingsTargetSpec(
            packageName = "com.android.settings",
            className = "com.android.settings.TetherSettings",
        ),
        SettingsTargetSpec(
            packageName = "com.oplus.wirelesssettings",
            className = "com.oplus.wirelesssettings.Settings\$TetherSettingsActivity",
        ),
        SettingsTargetSpec(
            packageName = "com.coloros.wirelesssettings",
            className = "com.coloros.wirelesssettings.Settings\$TetherSettingsActivity",
        ),
        SettingsTargetSpec(action = Settings.ACTION_WIRELESS_SETTINGS),
        SettingsTargetSpec(action = Settings.ACTION_WIFI_SETTINGS),
        SettingsTargetSpec(action = Settings.ACTION_SETTINGS),
    )

    internal fun wifiSettingsSpecs(): List<SettingsTargetSpec> = listOf(
        SettingsTargetSpec(action = Settings.ACTION_WIFI_SETTINGS),
        SettingsTargetSpec(action = Settings.ACTION_WIRELESS_SETTINGS),
        SettingsTargetSpec(action = Settings.ACTION_SETTINGS),
    )

    internal fun notificationSettingsSpecs(
        packageName: String,
        uid: Int = 0,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): List<SettingsTargetSpec> = buildList {
        if (sdkInt >= Build.VERSION_CODES.O) {
            add(
                SettingsTargetSpec(
                    action = Settings.ACTION_APP_NOTIFICATION_SETTINGS,
                    extras = mapOf(Settings.EXTRA_APP_PACKAGE to packageName),
                ),
            )
        }
        add(
            SettingsTargetSpec(
                action = "android.settings.APP_NOTIFICATION_SETTINGS",
                extras = buildMap {
                    put("app_package", packageName)
                    if (uid > 0) put("app_uid", uid)
                },
            ),
        )
        add(
            SettingsTargetSpec(
                action = Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                packageUri = packageName,
            ),
        )
        add(SettingsTargetSpec(action = Settings.ACTION_SETTINGS))
    }

    internal fun batterySettingsSpecs(
        packageName: String,
        appLabel: String = "Servy",
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
        brand: String = Build.BRAND.orEmpty(),
    ): List<SettingsTargetSpec> {
        val isXiaomiFamily = manufacturer.equals("Xiaomi", ignoreCase = true) ||
            brand.equals("Redmi", ignoreCase = true) ||
            brand.equals("POCO", ignoreCase = true)
        return buildList {
            if (isXiaomiFamily) {
                add(
                    SettingsTargetSpec(
                        packageName = "com.miui.powerkeeper",
                        className = "com.miui.powerkeeper.ui.HiddenAppsConfigActivity",
                        extras = mapOf(
                            "package_name" to packageName,
                            "package_label" to appLabel,
                        ),
                    ),
                )
            }
            add(SettingsTargetSpec(action = Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            add(
                SettingsTargetSpec(
                    action = Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    packageUri = packageName,
                ),
            )
            add(SettingsTargetSpec(action = Settings.ACTION_BATTERY_SAVER_SETTINGS))
            add(SettingsTargetSpec(action = Settings.ACTION_SETTINGS))
        }
    }

    private fun SettingsTargetSpec.toIntent(needsNewTask: Boolean): Intent {
        val specExtras = extras
        return Intent().apply {
            if (action != null) setAction(action)
            if (packageName != null && className != null) {
                component = ComponentName(packageName, className)
            }
            if (packageUri != null) {
                data = Uri.fromParts("package", packageUri, null)
            }
            specExtras.forEach { (key, value) ->
                when (value) {
                    is String -> putExtra(key, value)
                    is Int -> putExtra(key, value)
                    is Boolean -> putExtra(key, value)
                }
            }
            if (needsNewTask) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun launchFirst(context: Context, specs: List<SettingsTargetSpec>): Boolean {
        val needsNewTask = context !is Activity
        for (spec in specs) {
            val launched = runCatching {
                context.startActivity(spec.toIntent(needsNewTask))
                true
            }.getOrDefault(false)
            if (launched) return true
        }
        return false
    }
}
