package com.example.ui.remote

import com.example.network.DiscoveredServyPeer
import com.example.network.PeerCertificateProbe
import com.example.network.RemoteDeviceTab
import com.example.network.RemoteFileEntry
import com.example.network.RemotePlaybackProgress
import com.example.network.RemoteServerInfo
import com.example.network.SavedPeerBookmark
import okhttp3.OkHttpClient

data class TlsVerificationPrompt(
    val host: String,
    val port: Int,
    val displayName: String,
    val probe: PeerCertificateProbe,
    val qrToken: String? = null,
)

data class PinAuthPrompt(
    val displayName: String,
    val host: String,
    val port: Int,
    val errorMessage: String? = null,
    val isSubmitting: Boolean = false,
)

data class RemoteTransferProgress(
    val label: String,
    val fileName: String,
    val transferredBytes: Long,
    val totalBytes: Long,
    val isPaused: Boolean = false,
    val statusNote: String? = null,
) {
    val fraction: Float?
        get() = if (totalBytes > 0L) (transferredBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else null
}

data class RemoteMediaPlayTarget(
    val file: RemoteFileEntry,
    val deviceId: String,
    val deviceName: String,
    val streamUrl: String,
    val resumePositionSec: Double,
    val queue: List<RemoteFileEntry>,
    val okHttpClient: OkHttpClient,
)

data class RemoteHubUiState(
    val isOpen: Boolean = false,
    val isScanning: Boolean = false,
    val scanError: String? = null,
    val discoveredPeers: List<DiscoveredServyPeer> = emptyList(),
    val savedPeers: List<SavedPeerBookmark> = emptyList(),
    val isConnecting: Boolean = false,
    val connectError: String? = null,
    val tlsPrompt: TlsVerificationPrompt? = null,
    val pinPrompt: PinAuthPrompt? = null,
    val connectedTitle: String? = null,
    val connectedUrl: String? = null,
    val connectedEncrypted: Boolean = false,
    val connectedFingerprintFormatted: String? = null,
    val serverInfo: RemoteServerInfo? = null,
    val devices: List<RemoteDeviceTab> = emptyList(),
    val selectedDeviceId: String = "phone",
    val currentPath: String = "/",
    val filterKind: String = "ALL",
    val searchQuery: String = "",
    val entries: List<RemoteFileEntry> = emptyList(),
    val canWrite: Boolean = false,
    val isLoadingFiles: Boolean = false,
    val filesError: String? = null,
    val continueWatching: List<RemotePlaybackProgress> = emptyList(),
    val activeTransfer: RemoteTransferProgress? = null,
    val activePlayer: RemoteMediaPlayTarget? = null,
)
