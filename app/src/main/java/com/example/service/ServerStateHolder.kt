package com.example.service

import com.example.network.InterfaceKind
import com.example.network.NetworkAddressInfo
import com.example.network.NetworkUtils
import com.example.server.HubTelemetrySnapshot
import com.example.server.TransferActivity
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class ServerStatus {
    STOPPED,
    STARTING,
    RUNNING,
    ERROR,
}

data class ServerRuntimeState(
    val status: ServerStatus = ServerStatus.STOPPED,
    val port: Int = 8443,
    val lastBoundPort: Int = -1,
    val encrypted: Boolean = true,
    val certFingerprint: String? = null,
    val localNsdInstanceId: String? = null,
    val sessionToken: String? = null,
    val qrTokenExpiresAtMs: Long = 0L,
    val addresses: List<NetworkAddressInfo> = NetworkUtils.getLocalAddresses(),
    val selectedAddressIndex: Int = 0,
    val activeConnections: Int = 0,
    val activeSessions: Int = 0,
    val registeredDevicesCount: Int = 0,
    val onlineDevicesCount: Int = 0,
    val readOnlyMode: Boolean = true,
    val bandwidthCapMbps: Int = 0,
    val bytesTransferred: Long = 0L,
    val recentActivities: List<TransferActivity> = emptyList(),
    val hubTelemetry: HubTelemetrySnapshot = HubTelemetrySnapshot(),
    val errorMessage: String? = null,
    val isRefreshingNetwork: Boolean = false,
    val lastNetworkRefreshedAtMs: Long = 0L,
    val isIgnoringBatteryOptimizations: Boolean = true,
    val hasNotificationPermission: Boolean = true,
) {
    val activeAddress: NetworkAddressInfo?
        get() = addresses.getOrNull(selectedAddressIndex) ?: addresses.firstOrNull()

    val displayUrl: String?
        get() {
            val ip = activeAddress?.ip ?: return null
            val scheme = if (encrypted) "https" else "http"
            return "$scheme://$ip:$port"
        }
}

object ServerStateHolder {
    private val _state = MutableStateFlow(ServerRuntimeState())
    val state: StateFlow<ServerRuntimeState> = _state.asStateFlow()

    private val _userMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val userMessages: SharedFlow<String> = _userMessages.asSharedFlow()

    fun postUserMessage(message: String) {
        if (message.isNotBlank()) {
            _userMessages.tryEmit(message)
        }
    }

    fun update(block: (ServerRuntimeState) -> ServerRuntimeState) {
        _state.update(block)
    }

    fun refreshAddresses(found: List<NetworkAddressInfo> = NetworkUtils.getLocalAddresses()) {
        _state.update { current ->
            val currentIp = current.activeAddress?.ip
            val prevHadDirect = current.addresses.any { it.kind == InterfaceKind.HOTSPOT || it.kind == InterfaceKind.USB }
            val newHasDirect = found.any { it.kind == InterfaceKind.HOTSPOT || it.kind == InterfaceKind.USB }
            val nextIndex = if (!prevHadDirect && newHasDirect) {
                0
            } else {
                found.indexOfFirst { it.ip == currentIp }.takeIf { it >= 0 } ?: 0
            }
            current.copy(
                addresses = found,
                selectedAddressIndex = nextIndex,
                lastNetworkRefreshedAtMs = System.currentTimeMillis(),
            )
        }
    }

    fun selectAddress(index: Int) {
        _state.update { current ->
            if (index in current.addresses.indices) {
                current.copy(selectedAddressIndex = index)
            } else {
                current
            }
        }
    }

    fun addActivity(activity: TransferActivity) {
        _state.update { current ->
            current.copy(
                recentActivities = (listOf(activity) + current.recentActivities).take(15)
            )
        }
    }

    fun addBytes(delta: Long) {
        if (delta <= 0L) return
        _state.update { it.copy(bytesTransferred = it.bytesTransferred + delta) }
    }

    fun updateHubTelemetry(snapshot: HubTelemetrySnapshot) {
        _state.update { it.copy(hubTelemetry = snapshot) }
    }

    fun clearActivities() {
        _state.update { it.copy(recentActivities = emptyList()) }
    }

    fun updateBackgroundHealth(
        isIgnoringBatteryOptimizations: Boolean,
        hasNotificationPermission: Boolean,
    ) {
        _state.update { current ->
            if (current.isIgnoringBatteryOptimizations == isIgnoringBatteryOptimizations &&
                current.hasNotificationPermission == hasNotificationPermission
            ) {
                current
            } else {
                current.copy(
                    isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
                    hasNotificationPermission = hasNotificationPermission,
                )
            }
        }
    }
}
