package com.example.server

import java.io.Closeable
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

data class DeviceTabSnapshot(
    val id: String,
    val name: String,
    val kind: String,
    val online: Boolean,
    val roots: List<String>,
    val createdAtMs: Long,
    val lastSeenAtMs: Long,
    val lastHostIp: String = "",
    val userAgentHint: String = "",
    val lastRoots: List<String> = emptyList(),
    val totalBytesShared: Long = 0L,
    val totalTransfersCount: Long = 0L,
    val sessionCount: Int = 0,
    val totalOnlineMs: Long = 0L,
    val connectedAtMs: Long = 0L,
    val writableRoots: List<String> = emptyList(),
)

data class DeviceTimelineEvent(
    val id: Long,
    val timestampMs: Long,
    val category: String,
    val title: String,
    val subtitle: String,
    val deviceId: String = "",
    val deviceName: String = "",
    val clientIp: String = "",
    val bytes: Long = 0L,
    val online: Boolean? = null,
)

data class ClientPeerSnapshot(
    val ip: String,
    val clientLabel: String = "",
    val activeSockets: Int = 0,
    val authenticated: Boolean = false,
    val bytesDownloaded: Long = 0L,
    val bytesUploaded: Long = 0L,
    val transferCount: Long = 0L,
    val lastAction: String = "",
    val lastFileName: String = "",
    val firstSeenAtMs: Long = 0L,
    val lastSeenAtMs: Long = 0L,
)

data class HubTelemetrySnapshot(
    val devices: List<DeviceTabSnapshot> = emptyList(),
    val clients: List<ClientPeerSnapshot> = emptyList(),
    val timeline: List<DeviceTimelineEvent> = emptyList(),
    val phoneBytesShared: Long = 0L,
    val phoneBytesUploaded: Long = 0L,
    val totalHubBytes: Long = 0L,
    val totalTransfersCount: Long = 0L,
    val hubStartedAtMs: Long = 0L,
    val lifetimeSessions: Int = 0,
)

interface RemoteHostSession : Closeable {
    fun listDirectory(virtualPath: String): Result<RemoteListResult>
    fun stat(virtualPath: String): RemoteFileMeta?
    fun readRange(virtualPath: String, start: Long, endInclusive: Long): ByteArray?
    fun readRangeAsync(virtualPath: String, start: Long, endInclusive: Long): java.util.concurrent.CompletableFuture<ByteArray?> =
        java.util.concurrent.CompletableFuture.completedFuture(readRange(virtualPath, start, endInclusive))
    fun readRangeAsync(
        virtualPath: String,
        start: Long,
        endInclusive: Long,
        urgent: Boolean,
    ): java.util.concurrent.CompletableFuture<ByteArray?> = readRangeAsync(virtualPath, start, endInclusive)
    fun readRangeAsyncWithId(
        virtualPath: String,
        start: Long,
        endInclusive: Long,
        urgent: Boolean = false,
    ): Pair<Int, java.util.concurrent.CompletableFuture<ByteArray?>> = -1 to readRangeAsync(virtualPath, start, endInclusive, urgent)
    fun cancelReadRequests(reqIds: List<Int>) {}
    fun sendP2pOffer(offerSdp: String): String? = null
    fun writableRoots(): List<String> = emptyList()
    fun canWritePath(virtualPath: String): Boolean {
        val roots = writableRoots()
        if (roots.isEmpty()) return false
        val clean = virtualPath.trim()
        if (!clean.startsWith("/") || clean == "/") return false
        val firstSeg = clean.removePrefix("/").substringBefore('/')
        return firstSeg.isNotEmpty() && roots.contains(firstSeg)
    }
    fun createDirectory(parentVirtualPath: String, name: String): Result<RemoteFileMeta> =
        Result.failure(UnsupportedOperationException("Remote host is read-only"))
    fun initWrite(
        parentVirtualPath: String,
        fileName: String,
        totalSize: Long,
        lastModified: Long = 0L,
    ): Result<RemoteWriteInit> =
        Result.failure(UnsupportedOperationException("Remote host is read-only"))
    fun writeChunk(
        writeId: String,
        offset: Long,
        bytes: ByteArray,
    ): Result<Unit> =
        Result.failure(UnsupportedOperationException("Remote host is read-only"))
    fun finishWrite(writeId: String): Result<RemoteFileMeta> =
        Result.failure(UnsupportedOperationException("Remote host is read-only"))
    fun abortWrite(writeId: String) {}
    fun ping(): Boolean
}

data class RemoteWriteInit(
    val writeId: String,
    val targetPath: String,
    val chunkSize: Int = 4 * 1024 * 1024,
)

data class RemoteFileMeta(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    val lastModified: Long,
    val mimeType: String,
    val mediaKind: String,
    val isMountRoot: Boolean = false,
)

data class RemoteListResult(
    val path: String,
    val entries: List<RemoteFileMeta>,
)

class DeviceHubRegistry(
    private val persistFile: File? = null,
    private val phoneNameProvider: () -> String = { "This Phone" },
    private val onStateChanged: (totalCustomDevices: Int, onlineCustomDevices: Int) -> Unit = { _, _ -> },
    private val onTelemetryChanged: (HubTelemetrySnapshot) -> Unit = {},
) {
    private class DeviceEntry(
        val id: String,
        @Volatile var name: String,
        val kind: String,
        @Volatile var hostSecretHash: String,
        val createdAtMs: Long,
        @Volatile var lastSeenAtMs: Long,
        @Volatile var roots: List<String> = emptyList(),
        @Volatile var lastRoots: List<String> = emptyList(),
        @Volatile var activeSession: RemoteHostSession? = null,
        @Volatile var lastHostIp: String = "",
        @Volatile var userAgentHint: String = "",
        @Volatile var totalBytesShared: Long = 0L,
        @Volatile var totalTransfersCount: Long = 0L,
        @Volatile var sessionCount: Int = 0,
        @Volatile var totalOnlineMs: Long = 0L,
        @Volatile var currentSessionStartedAtMs: Long = 0L,
        @Volatile var sessionBytesAccumulator: Long = 0L,
        @Volatile var writableRoots: List<String> = emptyList(),
    )

    private class ClientPeerEntry(
        val ip: String,
        @Volatile var clientLabel: String = "",
        @Volatile var activeSockets: Int = 0,
        @Volatile var authenticated: Boolean = false,
        @Volatile var bytesDownloaded: Long = 0L,
        @Volatile var bytesUploaded: Long = 0L,
        @Volatile var transferCount: Long = 0L,
        @Volatile var lastAction: String = "",
        @Volatile var lastFileName: String = "",
        val firstSeenAtMs: Long,
        @Volatile var lastSeenAtMs: Long,
    )

    sealed class RegisterResult {
        data class Ok(val snapshot: DeviceTabSnapshot, val hostSecret: String) : RegisterResult()
        data class Err(val code: Int, val message: String) : RegisterResult()
    }

    sealed class ClaimResult {
        data class Ok(val snapshot: DeviceTabSnapshot, val hostSecret: String) : ClaimResult()
        data class Err(val code: Int, val message: String) : ClaimResult()
    }

    sealed class AttachResult {
        data object Ok : AttachResult()
        data class Err(val wsCloseCode: Int, val reason: String) : AttachResult()
    }

    private val entries = ConcurrentHashMap<String, DeviceEntry>()
    private val clientPeers = ConcurrentHashMap<String, ClientPeerEntry>()
    private val timelineLock = Any()
    private val timelineEvents = ArrayList<DeviceTimelineEvent>(64)
    private val eventIdGen = AtomicLong(0L)

    private val phoneStatsLock = Any()
    @Volatile private var phoneOnline: Boolean = false
    @Volatile private var phoneEndpointUrl: String = ""
    @Volatile private var phoneHostLabel: String = ""
    @Volatile private var phoneRootsCache: List<String> = emptyList()
    @Volatile private var phoneCreatedAtMs: Long = System.currentTimeMillis()
    @Volatile private var phoneLastSeenAtMs: Long = System.currentTimeMillis()
    @Volatile private var phoneBytesShared: Long = 0L
    @Volatile private var phoneBytesUploaded: Long = 0L
    @Volatile private var phoneTransfersCount: Long = 0L
    @Volatile private var phoneSessionCount: Int = 0
    @Volatile private var phoneTotalOnlineMs: Long = 0L
    @Volatile private var phoneCurrentSessionStartedAtMs: Long = 0L
    @Volatile private var phoneSessionBytesAccumulator: Long = 0L

    private val rng = SecureRandom()
    private val revLock = ReentrantLock()
    private val revChanged = revLock.newCondition()
    private val revisionCounter = AtomicLong(1L)
    @Volatile private var lastThrottledSaveAtMs = 0L

    companion object {
        const val PHONE_DEVICE_ID = "phone"
        private const val MAX_CUSTOM_DEVICES = 16
        private const val MAX_NAME_LEN = 32
        private const val MAX_ROOTS_PER_DEVICE = 24
        private const val MAX_TIMELINE_EVENTS = 60
        private const val MAX_CLIENT_PEERS = 24
        private val VALID_DEVICE_ID = Regex("""^[a-zA-Z0-9_-]{4,40}$""")

        fun isValidDeviceId(id: String): Boolean = id == PHONE_DEVICE_ID || VALID_DEVICE_ID.matches(id)

        fun sha256Hex(raw: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        private fun constantTimeEqualsHex(a: String, b: String): Boolean {
            if (a.isEmpty() || b.isEmpty()) return false
            return MessageDigest.isEqual(a.toByteArray(Charsets.US_ASCII), b.toByteArray(Charsets.US_ASCII))
        }

        private fun sanitizeDisplayName(raw: String): String {
            val clean = buildString(raw.length) {
                for (ch in raw.trim()) {
                    if (ch >= ' ' && ch != '\u007F') append(ch)
                }
            }.replace(Regex("""\s+"""), " ").trim()
            return clean.take(MAX_NAME_LEN)
        }
    }

    init {
        loadFromDisk()
    }

    val revision: Long
        get() = revisionCounter.get()

    fun waitForRevisionChange(sinceRevision: Long, timeoutMs: Long): Long {
        if (revisionCounter.get() != sinceRevision || timeoutMs <= 0L) {
            return revisionCounter.get()
        }
        val deadline = System.currentTimeMillis() + timeoutMs
        revLock.withLock {
            while (revisionCounter.get() == sinceRevision) {
                val waitLeft = deadline - System.currentTimeMillis()
                if (waitLeft <= 0L) break
                runCatching { revChanged.await(waitLeft, TimeUnit.MILLISECONDS) }
            }
        }
        return revisionCounter.get()
    }

    private fun bumpRevision() {
        revisionCounter.incrementAndGet()
        revLock.withLock {
            revChanged.signalAll()
        }
        notifyCounts()
    }

    private fun notifyCounts() {
        val total = entries.size
        val online = entries.values.count { it.activeSession != null }
        onStateChanged(total, online)
        onTelemetryChanged(buildTelemetrySnapshot())
    }

    fun getDeviceDisplayName(deviceId: String): String {
        if (deviceId == PHONE_DEVICE_ID) {
            return sanitizeDisplayName(phoneNameProvider()).ifBlank { "This Phone" }
        }
        return entries[deviceId]?.name ?: "Device"
    }

    fun listSnapshots(phoneRoots: List<String>, phoneStartedAtMs: Long): List<DeviceTabSnapshot> {
        val now = System.currentTimeMillis()
        val phoneOnlineTime = synchronized(phoneStatsLock) {
            val live = if (phoneOnline && phoneCurrentSessionStartedAtMs > 0L) {
                (now - phoneCurrentSessionStartedAtMs).coerceAtLeast(0L)
            } else {
                0L
            }
            phoneTotalOnlineMs + live
        }
        val phone = DeviceTabSnapshot(
            id = PHONE_DEVICE_ID,
            name = sanitizeDisplayName(phoneNameProvider()).ifBlank { "This Phone" },
            kind = "phone",
            online = true,
            roots = phoneRoots,
            createdAtMs = phoneCreatedAtMs.coerceAtMost(phoneStartedAtMs),
            lastSeenAtMs = now,
            lastHostIp = phoneEndpointUrl,
            userAgentHint = phoneHostLabel,
            lastRoots = phoneRoots.ifEmpty { phoneRootsCache },
            totalBytesShared = phoneBytesShared,
            totalTransfersCount = phoneTransfersCount,
            sessionCount = phoneSessionCount,
            totalOnlineMs = phoneOnlineTime,
            connectedAtMs = phoneCurrentSessionStartedAtMs,
        )
        val customs = entries.values
            .sortedBy { it.createdAtMs }
            .map { toSnapshot(it, now) }
        return listOf(phone) + customs
    }

    fun buildTelemetrySnapshot(): HubTelemetrySnapshot {
        val now = System.currentTimeMillis()
        val phoneSnap = synchronized(phoneStatsLock) {
            val liveOnlineMs = if (phoneOnline && phoneCurrentSessionStartedAtMs > 0L) {
                (now - phoneCurrentSessionStartedAtMs).coerceAtLeast(0L)
            } else {
                0L
            }
            DeviceTabSnapshot(
                id = PHONE_DEVICE_ID,
                name = sanitizeDisplayName(phoneNameProvider()).ifBlank { "This Phone" },
                kind = "phone",
                online = phoneOnline,
                roots = if (phoneOnline) phoneRootsCache else emptyList(),
                createdAtMs = phoneCreatedAtMs,
                lastSeenAtMs = if (phoneOnline) now else phoneLastSeenAtMs,
                lastHostIp = phoneEndpointUrl,
                userAgentHint = phoneHostLabel.ifBlank { "Central Hub Host" },
                lastRoots = phoneRootsCache,
                totalBytesShared = phoneBytesShared,
                totalTransfersCount = phoneTransfersCount,
                sessionCount = phoneSessionCount,
                totalOnlineMs = phoneTotalOnlineMs + liveOnlineMs,
                connectedAtMs = if (phoneOnline) phoneCurrentSessionStartedAtMs else 0L,
            )
        }
        val customs = entries.values
            .sortedWith(compareByDescending<DeviceEntry> { it.activeSession != null }.thenByDescending { it.lastSeenAtMs })
            .map { toSnapshot(it, now) }
        val allDevices = listOf(phoneSnap) + customs

        val clients = clientPeers.values
            .sortedWith(
                compareByDescending<ClientPeerEntry> { it.activeSockets > 0 }
                    .thenByDescending { it.authenticated }
                    .thenByDescending { it.lastSeenAtMs }
            )
            .map { c ->
                ClientPeerSnapshot(
                    ip = c.ip,
                    clientLabel = c.clientLabel,
                    activeSockets = c.activeSockets.coerceAtLeast(0),
                    authenticated = c.authenticated,
                    bytesDownloaded = c.bytesDownloaded,
                    bytesUploaded = c.bytesUploaded,
                    transferCount = c.transferCount,
                    lastAction = c.lastAction,
                    lastFileName = c.lastFileName,
                    firstSeenAtMs = c.firstSeenAtMs,
                    lastSeenAtMs = c.lastSeenAtMs,
                )
            }

        val timeline = synchronized(timelineLock) { timelineEvents.toList() }
        val totalShared = phoneSnap.totalBytesShared + customs.sumOf { it.totalBytesShared } + phoneBytesUploaded
        val totalTransfers = phoneSnap.totalTransfersCount + customs.sumOf { it.totalTransfersCount }
        val totalSessions = phoneSnap.sessionCount + customs.sumOf { it.sessionCount }

        return HubTelemetrySnapshot(
            devices = allDevices,
            clients = clients,
            timeline = timeline,
            phoneBytesShared = phoneSnap.totalBytesShared,
            phoneBytesUploaded = phoneBytesUploaded,
            totalHubBytes = totalShared,
            totalTransfersCount = totalTransfers,
            hubStartedAtMs = if (phoneOnline) phoneCurrentSessionStartedAtMs else 0L,
            lifetimeSessions = totalSessions,
        )
    }

    fun getSnapshot(deviceId: String): DeviceTabSnapshot? {
        val e = entries[deviceId] ?: return null
        return toSnapshot(e, System.currentTimeMillis())
    }

    fun recordServerLifecycle(
        running: Boolean,
        endpointUrl: String,
        phoneRoots: List<String>,
        hostLabel: String = "Central Hub Host",
    ) {
        val now = System.currentTimeMillis()
        val cleanRoots = sanitizeRoots(phoneRoots)
        val phoneName = sanitizeDisplayName(phoneNameProvider()).ifBlank { "This Phone" }
        var sessionDuration = 0L
        var sessionBytes = 0L
        synchronized(phoneStatsLock) {
            if (cleanRoots.isNotEmpty()) phoneRootsCache = cleanRoots
            if (running) {
                val wasOnline = phoneOnline
                phoneOnline = true
                phoneEndpointUrl = endpointUrl.trim()
                phoneHostLabel = hostLabel
                phoneLastSeenAtMs = now
                if (!wasOnline) {
                    phoneSessionCount++
                    phoneCurrentSessionStartedAtMs = now
                    phoneSessionBytesAccumulator = 0L
                }
            } else {
                if (phoneOnline && phoneCurrentSessionStartedAtMs > 0L) {
                    sessionDuration = (now - phoneCurrentSessionStartedAtMs).coerceAtLeast(0L)
                    phoneTotalOnlineMs += sessionDuration
                }
                sessionBytes = phoneSessionBytesAccumulator
                phoneOnline = false
                phoneCurrentSessionStartedAtMs = 0L
                phoneSessionBytesAccumulator = 0L
                phoneLastSeenAtMs = now
            }
        }

        if (running) {
            appendTimelineEvent(
                category = "HUB_STARTED",
                title = "$phoneName hub online",
                subtitle = buildString {
                    if (endpointUrl.isNotBlank()) append(endpointUrl) else append("Server running")
                    if (cleanRoots.isNotEmpty()) append(" · ${cleanRoots.size} shared")
                },
                deviceId = PHONE_DEVICE_ID,
                deviceName = phoneName,
                clientIp = endpointUrl,
                online = true,
            )
        } else {
            appendTimelineEvent(
                category = "HUB_STOPPED",
                title = "$phoneName hub stopped",
                subtitle = formatDurationSummary(sessionDuration, sessionBytes),
                deviceId = PHONE_DEVICE_ID,
                deviceName = phoneName,
                bytes = sessionBytes,
                online = false,
            )
            // Mark any live peer socket counts 0 when server stops
            clientPeers.values.forEach { peer ->
                synchronized(peer) {
                    peer.activeSockets = 0
                    peer.authenticated = false
                }
            }
        }
        saveToDisk()
        notifyCounts()
    }

    fun registerDevice(rawName: String, kind: String = "browser"): RegisterResult {
        val name = sanitizeDisplayName(rawName)
        if (name.isBlank()) {
            return RegisterResult.Err(400, "Device name is required")
        }
        if (entries.size >= MAX_CUSTOM_DEVICES) {
            return RegisterResult.Err(400, "Maximum number of device tabs reached ($MAX_CUSTOM_DEVICES)")
        }
        val id = randomHex(8)
        val secret = randomHex(16)
        val now = System.currentTimeMillis()
        val entry = DeviceEntry(
            id = id,
            name = name,
            kind = if (kind == "browser") "browser" else "browser",
            hostSecretHash = sha256Hex(secret),
            createdAtMs = now,
            lastSeenAtMs = now,
        )
        entries[id] = entry
        appendTimelineEvent(
            category = "DEVICE_REGISTERED",
            title = "$name added to hub",
            subtitle = "New remote device tab registered",
            deviceId = id,
            deviceName = name,
        )
        saveToDisk()
        bumpRevision()
        return RegisterResult.Ok(toSnapshot(entry, now), secret)
    }

    fun verifyOwnerSecret(deviceId: String, hostSecret: String): Boolean {
        if (deviceId == PHONE_DEVICE_ID || !isValidDeviceId(deviceId) || hostSecret.isBlank()) return false
        val entry = entries[deviceId] ?: return false
        val candidateHash = sha256Hex(hostSecret)
        return synchronized(entry) {
            constantTimeEqualsHex(candidateHash, entry.hostSecretHash)
        }
    }

    fun filterOwnedDeviceIds(secretsByDevice: Map<String, String>): List<String> {
        if (secretsByDevice.isEmpty()) return emptyList()
        return secretsByDevice.entries.mapNotNull { (devId, sec) ->
            if (verifyOwnerSecret(devId, sec)) devId else null
        }
    }

    fun claimOfflineDevice(deviceId: String, hostSecret: String): ClaimResult {
        if (deviceId == PHONE_DEVICE_ID || !isValidDeviceId(deviceId)) {
            return ClaimResult.Err(400, "Invalid device ID")
        }
        val entry = entries[deviceId] ?: return ClaimResult.Err(404, "Device tab not found")
        if (hostSecret.isBlank()) {
            return ClaimResult.Err(403, "Only the device that created this tab can host it")
        }
        val candidateHash = sha256Hex(hostSecret)
        synchronized(entry) {
            if (!constantTimeEqualsHex(candidateHash, entry.hostSecretHash)) {
                return ClaimResult.Err(403, "Only the device that created this tab can host it")
            }
            if (entry.activeSession != null) {
                return ClaimResult.Err(409, "${entry.name} is already online in another tab")
            }
            val nextSecret = randomHex(16)
            entry.hostSecretHash = sha256Hex(nextSecret)
            saveToDisk()
            bumpRevision()
            return ClaimResult.Ok(toSnapshot(entry, System.currentTimeMillis()), nextSecret)
        }
    }

    fun renameDevice(deviceId: String, rawName: String, hostSecret: String): RegisterResult {
        if (deviceId == PHONE_DEVICE_ID || !isValidDeviceId(deviceId)) {
            return RegisterResult.Err(400, "Invalid device ID")
        }
        val entry = entries[deviceId] ?: return RegisterResult.Err(404, "Device tab not found")
        val name = sanitizeDisplayName(rawName)
        if (name.isBlank()) {
            return RegisterResult.Err(400, "Device name is required")
        }
        if (hostSecret.isBlank()) {
            return RegisterResult.Err(403, "Only the device that created this tab can rename it")
        }
        val candidateHash = sha256Hex(hostSecret)
        var oldName = ""
        synchronized(entry) {
            if (!constantTimeEqualsHex(candidateHash, entry.hostSecretHash)) {
                return RegisterResult.Err(403, "Only the device that created this tab can rename it")
            }
            oldName = entry.name
            entry.name = name
        }
        if (oldName != name) {
            appendTimelineEvent(
                category = "DEVICE_RENAMED",
                title = "Renamed $oldName → $name",
                subtitle = "Device tab updated",
                deviceId = deviceId,
                deviceName = name,
            )
        }
        saveToDisk()
        bumpRevision()
        return RegisterResult.Ok(toSnapshot(entry, System.currentTimeMillis()), "")
    }

    fun removeDevice(deviceId: String, hostSecret: String): RegisterResult {
        if (deviceId == PHONE_DEVICE_ID || !isValidDeviceId(deviceId)) {
            return RegisterResult.Err(400, "Invalid device ID")
        }
        val entry = entries[deviceId] ?: return RegisterResult.Err(404, "Device tab not found")
        if (hostSecret.isBlank()) {
            return RegisterResult.Err(403, "Only the device that created this tab can remove it")
        }
        val candidateHash = sha256Hex(hostSecret)
        val isOwner = synchronized(entry) {
            constantTimeEqualsHex(candidateHash, entry.hostSecretHash)
        }
        if (!isOwner) {
            return RegisterResult.Err(403, "Only the device that created this tab can remove it")
        }
        val removed = entries.remove(deviceId) ?: return RegisterResult.Err(404, "Device tab not found")
        val oldSession = synchronized(removed) {
            val s = removed.activeSession
            removed.activeSession = null
            s
        }
        runCatching { oldSession?.close() }
        appendTimelineEvent(
            category = "DEVICE_REMOVED",
            title = "${removed.name} removed",
            subtitle = "Removed from central hub",
            deviceId = deviceId,
            deviceName = removed.name,
            bytes = removed.totalBytesShared,
            online = false,
        )
        saveToDisk()
        bumpRevision()
        return RegisterResult.Ok(toSnapshot(removed, System.currentTimeMillis()), "")
    }

    fun attachHostSession(
        deviceId: String,
        hostSecret: String,
        roots: List<String>,
        session: RemoteHostSession,
        hostIp: String = "",
        userAgentHint: String = "",
        writableRoots: List<String> = emptyList(),
    ): AttachResult {
        if (deviceId == PHONE_DEVICE_ID || !isValidDeviceId(deviceId)) {
            return AttachResult.Err(4004, "Unknown device")
        }
        val entry = entries[deviceId] ?: return AttachResult.Err(4004, "Device tab not found")
        val candidateHash = sha256Hex(hostSecret)
        val now = System.currentTimeMillis()
        val cleanRoots = sanitizeRoots(roots)
        val cleanWritable = sanitizeRoots(writableRoots).filter { cleanRoots.contains(it) }
        val cleanIp = hostIp.trim()
        val cleanUa = userAgentHint.trim().take(48)
        synchronized(entry) {
            if (!constantTimeEqualsHex(candidateHash, entry.hostSecretHash)) {
                return AttachResult.Err(4003, "Invalid device host secret — claim device first")
            }
            if (entry.activeSession != null) {
                return AttachResult.Err(4009, "Device is already sharing in another tab")
            }
            entry.activeSession = session
            entry.roots = cleanRoots
            entry.writableRoots = cleanWritable
            if (cleanRoots.isNotEmpty()) entry.lastRoots = cleanRoots
            entry.lastSeenAtMs = now
            entry.currentSessionStartedAtMs = now
            entry.sessionBytesAccumulator = 0L
            entry.sessionCount++
            if (cleanIp.isNotBlank()) entry.lastHostIp = cleanIp
            if (cleanUa.isNotBlank()) entry.userAgentHint = cleanUa
        }
        appendTimelineEvent(
            category = "DEVICE_ONLINE",
            title = "${entry.name} connected",
            subtitle = buildString {
                if (cleanUa.isNotBlank()) append(cleanUa) else if (cleanIp.isNotBlank()) append(cleanIp) else append("Host online")
                if (cleanUa.isNotBlank() && cleanIp.isNotBlank()) append(" ($cleanIp)")
                if (cleanRoots.isNotEmpty()) append(" · Sharing: ${cleanRoots.joinToString(", ")}")
            },
            deviceId = entry.id,
            deviceName = entry.name,
            clientIp = cleanIp,
            online = true,
        )
        saveToDisk()
        bumpRevision()
        return AttachResult.Ok
    }

    fun updateHostRoots(
        deviceId: String,
        session: RemoteHostSession,
        roots: List<String>,
        writableRoots: List<String> = emptyList(),
    ) {
        val entry = entries[deviceId] ?: return
        val cleanRoots = sanitizeRoots(roots)
        val cleanWritable = sanitizeRoots(writableRoots).filter { cleanRoots.contains(it) }
        val changed = synchronized(entry) {
            if (entry.activeSession !== session) return
            val diff = entry.roots != cleanRoots || entry.writableRoots != cleanWritable
            entry.roots = cleanRoots
            entry.writableRoots = cleanWritable
            if (cleanRoots.isNotEmpty()) entry.lastRoots = cleanRoots
            entry.lastSeenAtMs = System.currentTimeMillis()
            diff
        }
        if (changed) {
            appendTimelineEvent(
                category = "ROOTS_UPDATED",
                title = "${entry.name} updated folders",
                subtitle = if (cleanRoots.isEmpty()) "No folders shared" else cleanRoots.joinToString(", "),
                deviceId = entry.id,
                deviceName = entry.name,
                clientIp = entry.lastHostIp,
            )
            saveToDisk()
        }
        bumpRevision()
    }

    fun touchHost(deviceId: String, session: RemoteHostSession) {
        val entry = entries[deviceId] ?: return
        if (entry.activeSession === session) {
            entry.lastSeenAtMs = System.currentTimeMillis()
        }
    }

    fun detachHostSession(deviceId: String, session: RemoteHostSession) {
        val entry = entries[deviceId] ?: return
        val now = System.currentTimeMillis()
        var sessionDur = 0L
        var sessionBytes = 0L
        val detached = synchronized(entry) {
            if (entry.activeSession !== session) return@synchronized false
            entry.activeSession = null
            if (entry.roots.isNotEmpty()) entry.lastRoots = entry.roots
            entry.roots = emptyList()
            entry.writableRoots = emptyList()
            if (entry.currentSessionStartedAtMs > 0L) {
                sessionDur = (now - entry.currentSessionStartedAtMs).coerceAtLeast(0L)
                entry.totalOnlineMs += sessionDur
            }
            sessionBytes = entry.sessionBytesAccumulator
            entry.currentSessionStartedAtMs = 0L
            entry.sessionBytesAccumulator = 0L
            entry.lastSeenAtMs = now
            true
        }
        if (detached) {
            appendTimelineEvent(
                category = "DEVICE_OFFLINE",
                title = "${entry.name} went offline",
                subtitle = formatDurationSummary(sessionDur, sessionBytes),
                deviceId = entry.id,
                deviceName = entry.name,
                clientIp = entry.lastHostIp,
                bytes = sessionBytes,
                online = false,
            )
            saveToDisk()
            bumpRevision()
        }
    }

    fun getActiveSession(deviceId: String): RemoteHostSession? {
        if (deviceId == PHONE_DEVICE_ID || !isValidDeviceId(deviceId)) return null
        return entries[deviceId]?.activeSession
    }

    fun closeAllSessions() {
        val now = System.currentTimeMillis()
        val detachedList = mutableListOf<Triple<DeviceEntry, Long, Long>>()
        val active = entries.values.mapNotNull { entry ->
            synchronized(entry) {
                val s = entry.activeSession
                if (s != null) {
                    entry.activeSession = null
                    if (entry.roots.isNotEmpty()) entry.lastRoots = entry.roots
                    entry.roots = emptyList()
                    entry.writableRoots = emptyList()
                    val dur = if (entry.currentSessionStartedAtMs > 0L) (now - entry.currentSessionStartedAtMs).coerceAtLeast(0L) else 0L
                    entry.totalOnlineMs += dur
                    val bytes = entry.sessionBytesAccumulator
                    entry.currentSessionStartedAtMs = 0L
                    entry.sessionBytesAccumulator = 0L
                    entry.lastSeenAtMs = now
                    detachedList += Triple(entry, dur, bytes)
                }
                s
            }
        }
        active.forEach { runCatching { it.close() } }
        detachedList.forEach { (entry, dur, bytes) ->
            appendTimelineEvent(
                category = "DEVICE_OFFLINE",
                title = "${entry.name} disconnected",
                subtitle = formatDurationSummary(dur, bytes),
                deviceId = entry.id,
                deviceName = entry.name,
                clientIp = entry.lastHostIp,
                bytes = bytes,
                online = false,
            )
        }
        if (detachedList.isNotEmpty()) {
            saveToDisk()
        }
        bumpRevision()
    }

    fun recordBytesServed(
        deviceId: String,
        bytes: Long,
        clientIp: String = "",
        clientLabel: String = "",
        countAsTransfer: Boolean = false,
        action: String = "",
        fileName: String = "",
    ) {
        if (bytes <= 0L && !countAsTransfer) return
        val now = System.currentTimeMillis()
        if (deviceId == PHONE_DEVICE_ID) {
            synchronized(phoneStatsLock) {
                if (bytes > 0L) {
                    phoneBytesShared += bytes
                    phoneSessionBytesAccumulator += bytes
                }
                if (countAsTransfer) phoneTransfersCount++
                phoneLastSeenAtMs = now
            }
        } else {
            val entry = entries[deviceId]
            if (entry != null) {
                synchronized(entry) {
                    if (bytes > 0L) {
                        entry.totalBytesShared += bytes
                        entry.sessionBytesAccumulator += bytes
                    }
                    if (countAsTransfer) entry.totalTransfersCount++
                    entry.lastSeenAtMs = now
                }
            }
        }

        if (clientIp.isNotBlank()) {
            val peer = getOrCreatePeer(clientIp, clientLabel, now)
            synchronized(peer) {
                if (clientLabel.isNotBlank()) peer.clientLabel = clientLabel
                if (bytes > 0L) peer.bytesDownloaded += bytes
                if (countAsTransfer) peer.transferCount++
                if (action.isNotBlank()) peer.lastAction = action
                if (fileName.isNotBlank()) peer.lastFileName = fileName
                peer.lastSeenAtMs = now
            }
        }

        maybeThrottledSaveAndNotify(now, immediate = countAsTransfer)
    }

    fun recordTransferEvent(
        sourceDeviceId: String,
        action: String,
        fileName: String,
        bytes: Long,
        clientIp: String,
        clientLabel: String = "",
    ) {
        val now = System.currentTimeMillis()
        val isUploadAction = action.equals("Upload", ignoreCase = true)
        val isUploadToPhone = isUploadAction && sourceDeviceId == PHONE_DEVICE_ID
        val sourceName = getDeviceDisplayName(sourceDeviceId)

        if (isUploadToPhone) {
            synchronized(phoneStatsLock) {
                if (bytes > 0L) phoneBytesUploaded += bytes
                phoneTransfersCount++
                phoneLastSeenAtMs = now
            }
        } else if (sourceDeviceId == PHONE_DEVICE_ID) {
            synchronized(phoneStatsLock) {
                phoneTransfersCount++
                phoneLastSeenAtMs = now
            }
        } else {
            entries[sourceDeviceId]?.let { entry ->
                synchronized(entry) {
                    if (isUploadAction && bytes > 0L) {
                        entry.totalBytesShared += bytes
                        entry.sessionBytesAccumulator += bytes
                    }
                    entry.totalTransfersCount++
                    entry.lastSeenAtMs = now
                }
            }
        }

        if (clientIp.isNotBlank()) {
            val peer = getOrCreatePeer(clientIp, clientLabel, now)
            synchronized(peer) {
                if (clientLabel.isNotBlank()) peer.clientLabel = clientLabel
                if (isUploadAction && bytes > 0L) peer.bytesUploaded += bytes
                peer.transferCount++
                peer.lastAction = action
                peer.lastFileName = fileName
                peer.lastSeenAtMs = now
            }
        }

        val category = when (action.lowercase()) {
            "upload" -> "TRANSFER_UPLOAD"
            "stream" -> "TRANSFER_STREAM"
            "download", "zip" -> "TRANSFER_DOWNLOAD"
            else -> "TRANSFER"
        }
        val who = clientLabel.ifBlank { clientIp }.ifBlank { "Browser" }
        appendTimelineEvent(
            category = category,
            title = "$action · $fileName",
            subtitle = "$sourceName → $who",
            deviceId = sourceDeviceId,
            deviceName = sourceName,
            clientIp = clientIp,
            bytes = bytes,
        )
        saveToDisk()
        notifyCounts()
    }

    fun onClientSocketChanged(clientIp: String, delta: Int, clientLabel: String = "") {
        if (clientIp.isBlank()) return
        val now = System.currentTimeMillis()
        val peer = getOrCreatePeer(clientIp, clientLabel, now)
        synchronized(peer) {
            peer.activeSockets = (peer.activeSockets + delta).coerceAtLeast(0)
            if (clientLabel.isNotBlank()) peer.clientLabel = clientLabel
            peer.lastSeenAtMs = now
        }
        notifyCounts()
    }

    fun touchClientMeta(clientIp: String, clientLabel: String) {
        if (clientIp.isBlank() || clientLabel.isBlank()) return
        val peer = clientPeers[clientIp] ?: return
        synchronized(peer) {
            if (peer.clientLabel.isBlank()) peer.clientLabel = clientLabel
            peer.lastSeenAtMs = System.currentTimeMillis()
        }
    }

    fun recordClientAuthenticated(clientIp: String, via: String, clientLabel: String = "") {
        if (clientIp.isBlank()) return
        val now = System.currentTimeMillis()
        val peer = getOrCreatePeer(clientIp, clientLabel, now)
        synchronized(peer) {
            peer.authenticated = true
            if (clientLabel.isNotBlank()) peer.clientLabel = clientLabel
            if (peer.lastAction.isBlank()) peer.lastAction = "Signed In"
            peer.lastSeenAtMs = now
        }
        val label = clientLabel.ifBlank { clientIp }
        appendTimelineEvent(
            category = "CLIENT_AUTH",
            title = "Viewer signed in",
            subtitle = "$label ($clientIp) · via ${if (via == "qr_token") "QR link" else "PIN"}",
            clientIp = clientIp,
            online = true,
        )
        saveToDisk()
        notifyCounts()
    }

    fun clearAuthenticatedClients() {
        clientPeers.values.forEach { peer ->
            synchronized(peer) { peer.authenticated = false }
        }
        appendTimelineEvent(
            category = "CLIENT_REVOKED",
            title = "Signed out all browser viewers",
            subtitle = "All active web sessions were revoked",
        )
        saveToDisk()
        notifyCounts()
    }

    fun clearActivityHistory() {
        synchronized(timelineLock) {
            timelineEvents.clear()
        }
        clientPeers.entries.removeIf { it.value.activeSockets <= 0 && !it.value.authenticated }
        clientPeers.values.forEach { peer ->
            synchronized(peer) {
                peer.bytesDownloaded = 0L
                peer.bytesUploaded = 0L
                peer.transferCount = 0L
                peer.lastAction = ""
                peer.lastFileName = ""
            }
        }
        saveToDisk()
        notifyCounts()
    }

    private fun maybeThrottledSaveAndNotify(now: Long, immediate: Boolean) {
        if (immediate || now - lastThrottledSaveAtMs >= 3_000L) {
            lastThrottledSaveAtMs = now
            if (immediate) saveToDisk()
            notifyCounts()
        }
    }

    private fun getOrCreatePeer(ip: String, clientLabel: String, now: Long): ClientPeerEntry {
        clientPeers[ip]?.let { return it }
        if (clientPeers.size >= MAX_CLIENT_PEERS) {
            val victim = clientPeers.values
                .filter { it.activeSockets <= 0 && !it.authenticated }
                .minByOrNull { it.lastSeenAtMs }
            if (victim != null) clientPeers.remove(victim.ip)
        }
        val created = ClientPeerEntry(
            ip = ip,
            clientLabel = clientLabel,
            firstSeenAtMs = now,
            lastSeenAtMs = now,
        )
        return clientPeers.putIfAbsent(ip, created) ?: created
    }

    private fun appendTimelineEvent(
        category: String,
        title: String,
        subtitle: String,
        deviceId: String = "",
        deviceName: String = "",
        clientIp: String = "",
        bytes: Long = 0L,
        online: Boolean? = null,
    ) {
        val ev = DeviceTimelineEvent(
            id = eventIdGen.incrementAndGet(),
            timestampMs = System.currentTimeMillis(),
            category = category,
            title = title,
            subtitle = subtitle,
            deviceId = deviceId,
            deviceName = deviceName,
            clientIp = clientIp,
            bytes = bytes,
            online = online,
        )
        synchronized(timelineLock) {
            timelineEvents.add(0, ev)
            while (timelineEvents.size > MAX_TIMELINE_EVENTS) {
                timelineEvents.removeAt(timelineEvents.lastIndex)
            }
        }
    }

    private fun formatDurationSummary(durationMs: Long, bytesServed: Long): String {
        val parts = mutableListOf<String>()
        if (durationMs >= 1_000L) {
            val sec = durationMs / 1_000L
            val h = sec / 3600L
            val m = (sec % 3600L) / 60L
            val s = sec % 60L
            val durStr = when {
                h > 0L -> "${h}h ${m}m"
                m > 0L -> "${m}m ${s}s"
                else -> "${s}s"
            }
            parts += "Online $durStr"
        }
        if (bytesServed > 0L) {
            parts += "${formatCompactBytes(bytesServed)} shared"
        }
        return if (parts.isEmpty()) "Session ended" else parts.joinToString(" · ")
    }

    private fun formatCompactBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return "%.1f KB".format(kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return "%.1f MB".format(mb)
        val gb = mb / 1024.0
        return "%.2f GB".format(gb)
    }

    private fun toSnapshot(e: DeviceEntry, now: Long): DeviceTabSnapshot {
        val liveSessionMs = if (e.activeSession != null && e.currentSessionStartedAtMs > 0L) {
            (now - e.currentSessionStartedAtMs).coerceAtLeast(0L)
        } else {
            0L
        }
        return DeviceTabSnapshot(
            id = e.id,
            name = e.name,
            kind = e.kind,
            online = e.activeSession != null,
            roots = e.roots,
            createdAtMs = e.createdAtMs,
            lastSeenAtMs = if (e.activeSession != null) now else e.lastSeenAtMs,
            lastHostIp = e.lastHostIp,
            userAgentHint = e.userAgentHint,
            lastRoots = if (e.roots.isNotEmpty()) e.roots else e.lastRoots,
            totalBytesShared = e.totalBytesShared,
            totalTransfersCount = e.totalTransfersCount,
            sessionCount = e.sessionCount,
            totalOnlineMs = e.totalOnlineMs + liveSessionMs,
            connectedAtMs = if (e.activeSession != null) e.currentSessionStartedAtMs else 0L,
            writableRoots = if (e.activeSession != null) e.writableRoots else emptyList(),
        )
    }

    private fun sanitizeRoots(roots: List<String>): List<String> =
        roots.mapNotNull { r ->
            val clean = sanitizeDisplayName(r.replace('/', ' ').replace('\\', ' '))
            clean.takeIf { it.isNotBlank() }
        }.distinct().take(MAX_ROOTS_PER_DEVICE)

    private fun randomHex(numBytes: Int): String {
        val b = ByteArray(numBytes)
        rng.nextBytes(b)
        return b.joinToString("") { "%02x".format(it) }
    }

    @Synchronized
    private fun loadFromDisk() {
        val file = persistFile ?: return
        if (!file.exists() || !file.isFile) return
        val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()?.trim().orEmpty()
        if (raw.isEmpty()) return
        val rootObj = runCatching { MiniJson.parseObject(raw) }.getOrNull() ?: return

        (rootObj["phoneStats"] as? Map<*, *>)?.let { ps ->
            synchronized(phoneStatsLock) {
                phoneCreatedAtMs = (ps["createdAt"] as? Number)?.toLong() ?: phoneCreatedAtMs
                phoneLastSeenAtMs = (ps["lastSeenAt"] as? Number)?.toLong() ?: phoneLastSeenAtMs
                phoneBytesShared = (ps["bytesShared"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
                phoneBytesUploaded = (ps["bytesUploaded"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
                phoneTransfersCount = (ps["transfersCount"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
                phoneSessionCount = (ps["sessionCount"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0
                phoneTotalOnlineMs = (ps["totalOnlineMs"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
                val savedRoots = (ps["lastRoots"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
                phoneRootsCache = sanitizeRoots(savedRoots)
            }
        }

        val list = rootObj["devices"] as? List<*> ?: emptyList<Any?>()
        list.forEach { item ->
            val map = item as? Map<*, *> ?: return@forEach
            val id = map["id"] as? String ?: return@forEach
            val name = map["name"] as? String ?: return@forEach
            val hash = map["secretHash"] as? String ?: return@forEach
            if (!isValidDeviceId(id) || id == PHONE_DEVICE_ID || name.isBlank() || hash.length != 64) return@forEach
            val createdAt = (map["createdAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
            val lastSeenAt = (map["lastSeenAt"] as? Number)?.toLong() ?: createdAt
            val savedRoots = (map["lastRoots"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
            entries[id] = DeviceEntry(
                id = id,
                name = sanitizeDisplayName(name).ifBlank { "Device" },
                kind = "browser",
                hostSecretHash = hash,
                createdAtMs = createdAt,
                lastSeenAtMs = lastSeenAt,
                lastRoots = sanitizeRoots(savedRoots),
                lastHostIp = map["lastHostIp"] as? String ?: "",
                userAgentHint = map["userAgentHint"] as? String ?: "",
                totalBytesShared = (map["bytesShared"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L,
                totalTransfersCount = (map["transfersCount"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L,
                sessionCount = (map["sessionCount"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0,
                totalOnlineMs = (map["totalOnlineMs"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L,
            )
        }

        val peersRaw = rootObj["clients"] as? List<*> ?: emptyList<Any?>()
        peersRaw.forEach { item ->
            val map = item as? Map<*, *> ?: return@forEach
            val ip = map["ip"] as? String ?: return@forEach
            if (ip.isBlank()) return@forEach
            val firstSeen = (map["firstSeenAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
            val lastSeen = (map["lastSeenAt"] as? Number)?.toLong() ?: firstSeen
            clientPeers[ip] = ClientPeerEntry(
                ip = ip,
                clientLabel = map["label"] as? String ?: "",
                bytesDownloaded = (map["bytesDownloaded"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L,
                bytesUploaded = (map["bytesUploaded"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L,
                transferCount = (map["transferCount"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L,
                lastAction = map["lastAction"] as? String ?: "",
                lastFileName = map["lastFileName"] as? String ?: "",
                firstSeenAtMs = firstSeen,
                lastSeenAtMs = lastSeen,
            )
        }

        val timelineRaw = rootObj["timeline"] as? List<*> ?: emptyList<Any?>()
        var maxEventId = 0L
        synchronized(timelineLock) {
            timelineEvents.clear()
            timelineRaw.take(MAX_TIMELINE_EVENTS).forEach { item ->
                val map = item as? Map<*, *> ?: return@forEach
                val id = (map["id"] as? Number)?.toLong() ?: (maxEventId + 1L)
                if (id > maxEventId) maxEventId = id
                val ts = (map["ts"] as? Number)?.toLong() ?: return@forEach
                val title = map["title"] as? String ?: return@forEach
                val onlineVal = when (map["online"]) {
                    true -> true
                    false -> false
                    else -> null
                }
                timelineEvents += DeviceTimelineEvent(
                    id = id,
                    timestampMs = ts,
                    category = map["category"] as? String ?: "INFO",
                    title = title,
                    subtitle = map["subtitle"] as? String ?: "",
                    deviceId = map["deviceId"] as? String ?: "",
                    deviceName = map["deviceName"] as? String ?: "",
                    clientIp = map["clientIp"] as? String ?: "",
                    bytes = (map["bytes"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L,
                    online = onlineVal,
                )
            }
        }
        eventIdGen.set(maxEventId)
        notifyCounts()
    }

    @Synchronized
    private fun saveToDisk() {
        val file = persistFile ?: return
        val phoneStatsObj = synchronized(phoneStatsLock) {
            MiniJson.obj(
                "createdAt" to phoneCreatedAtMs,
                "lastSeenAt" to phoneLastSeenAtMs,
                "bytesShared" to phoneBytesShared,
                "bytesUploaded" to phoneBytesUploaded,
                "transfersCount" to phoneTransfersCount,
                "sessionCount" to phoneSessionCount,
                "totalOnlineMs" to phoneTotalOnlineMs,
                "lastRoots" to MiniJson.RawJson(MiniJson.arr(phoneRootsCache.map { "\"${MiniJson.escape(it)}\"" })),
            )
        }
        val items = entries.values
            .sortedBy { it.createdAtMs }
            .map { e ->
                MiniJson.obj(
                    "id" to e.id,
                    "name" to e.name,
                    "kind" to e.kind,
                    "secretHash" to e.hostSecretHash,
                    "createdAt" to e.createdAtMs,
                    "lastSeenAt" to e.lastSeenAtMs,
                    "lastHostIp" to e.lastHostIp,
                    "userAgentHint" to e.userAgentHint,
                    "lastRoots" to MiniJson.RawJson(MiniJson.arr(e.lastRoots.map { "\"${MiniJson.escape(it)}\"" })),
                    "bytesShared" to e.totalBytesShared,
                    "transfersCount" to e.totalTransfersCount,
                    "sessionCount" to e.sessionCount,
                    "totalOnlineMs" to e.totalOnlineMs,
                )
            }
        val peerItems = clientPeers.values
            .sortedByDescending { it.lastSeenAtMs }
            .take(MAX_CLIENT_PEERS)
            .map { p ->
                MiniJson.obj(
                    "ip" to p.ip,
                    "label" to p.clientLabel,
                    "bytesDownloaded" to p.bytesDownloaded,
                    "bytesUploaded" to p.bytesUploaded,
                    "transferCount" to p.transferCount,
                    "lastAction" to p.lastAction,
                    "lastFileName" to p.lastFileName,
                    "firstSeenAt" to p.firstSeenAtMs,
                    "lastSeenAt" to p.lastSeenAtMs,
                )
            }
        val timelineItems = synchronized(timelineLock) {
            timelineEvents.take(MAX_TIMELINE_EVENTS).map { ev ->
                val fields = mutableListOf<Pair<String, Any?>>(
                    "id" to ev.id,
                    "ts" to ev.timestampMs,
                    "category" to ev.category,
                    "title" to ev.title,
                    "subtitle" to ev.subtitle,
                    "deviceId" to ev.deviceId,
                    "deviceName" to ev.deviceName,
                    "clientIp" to ev.clientIp,
                    "bytes" to ev.bytes,
                )
                if (ev.online != null) fields += "online" to ev.online
                MiniJson.obj(*fields.toTypedArray())
            }
        }
        val payload = MiniJson.obj(
            "phoneStats" to MiniJson.RawJson(phoneStatsObj),
            "devices" to MiniJson.RawJson(MiniJson.arr(items)),
            "clients" to MiniJson.RawJson(MiniJson.arr(peerItems)),
            "timeline" to MiniJson.RawJson(MiniJson.arr(timelineItems)),
        )
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(payload, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(payload, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }
}
