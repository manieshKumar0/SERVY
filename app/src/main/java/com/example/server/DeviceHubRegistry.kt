package com.example.server

import java.io.Closeable
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

data class DeviceTabSnapshot(
    val id: String,
    val name: String,
    val kind: String,
    val online: Boolean,
    val roots: List<String>,
    val createdAtMs: Long,
    val lastSeenAtMs: Long,
)

interface RemoteHostSession : Closeable {
    fun listDirectory(virtualPath: String): Result<RemoteListResult>
    fun stat(virtualPath: String): RemoteFileMeta?
    fun readRange(virtualPath: String, start: Long, endInclusive: Long): ByteArray?
    fun readRangeAsync(virtualPath: String, start: Long, endInclusive: Long): java.util.concurrent.CompletableFuture<ByteArray?> =
        java.util.concurrent.CompletableFuture.completedFuture(readRange(virtualPath, start, endInclusive))
    fun ping(): Boolean
}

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
) {
    private class DeviceEntry(
        val id: String,
        @Volatile var name: String,
        val kind: String,
        @Volatile var hostSecretHash: String,
        val createdAtMs: Long,
        @Volatile var lastSeenAtMs: Long,
        @Volatile var roots: List<String> = emptyList(),
        @Volatile var activeSession: RemoteHostSession? = null,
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
    private val rng = SecureRandom()
    private val revLock = Object()
    private val revisionCounter = AtomicLong(1L)

    companion object {
        const val PHONE_DEVICE_ID = "phone"
        private const val MAX_CUSTOM_DEVICES = 16
        private const val MAX_NAME_LEN = 32
        private const val MAX_ROOTS_PER_DEVICE = 24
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
        synchronized(revLock) {
            while (revisionCounter.get() == sinceRevision) {
                val waitLeft = deadline - System.currentTimeMillis()
                if (waitLeft <= 0L) break
                runCatching { revLock.wait(waitLeft) }
            }
        }
        return revisionCounter.get()
    }

    private fun bumpRevision() {
        revisionCounter.incrementAndGet()
        synchronized(revLock) {
            revLock.notifyAll()
        }
        notifyCounts()
    }

    private fun notifyCounts() {
        val total = entries.size
        val online = entries.values.count { it.activeSession != null }
        onStateChanged(total, online)
    }

    fun listSnapshots(phoneRoots: List<String>, phoneStartedAtMs: Long): List<DeviceTabSnapshot> {
        val phone = DeviceTabSnapshot(
            id = PHONE_DEVICE_ID,
            name = sanitizeDisplayName(phoneNameProvider()).ifBlank { "This Phone" },
            kind = "phone",
            online = true,
            roots = phoneRoots,
            createdAtMs = phoneStartedAtMs,
            lastSeenAtMs = System.currentTimeMillis(),
        )
        val customs = entries.values
            .sortedBy { it.createdAtMs }
            .map { toSnapshot(it) }
        return listOf(phone) + customs
    }

    fun getSnapshot(deviceId: String): DeviceTabSnapshot? {
        val e = entries[deviceId] ?: return null
        return toSnapshot(e)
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
        saveToDisk()
        bumpRevision()
        return RegisterResult.Ok(toSnapshot(entry), secret)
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
            return ClaimResult.Ok(toSnapshot(entry), nextSecret)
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
        synchronized(entry) {
            if (!constantTimeEqualsHex(candidateHash, entry.hostSecretHash)) {
                return RegisterResult.Err(403, "Only the device that created this tab can rename it")
            }
            entry.name = name
        }
        saveToDisk()
        bumpRevision()
        return RegisterResult.Ok(toSnapshot(entry), "")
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
        saveToDisk()
        bumpRevision()
        return RegisterResult.Ok(toSnapshot(removed), "")
    }

    fun attachHostSession(
        deviceId: String,
        hostSecret: String,
        roots: List<String>,
        session: RemoteHostSession,
    ): AttachResult {
        if (deviceId == PHONE_DEVICE_ID || !isValidDeviceId(deviceId)) {
            return AttachResult.Err(4004, "Unknown device")
        }
        val entry = entries[deviceId] ?: return AttachResult.Err(4004, "Device tab not found")
        val candidateHash = sha256Hex(hostSecret)
        synchronized(entry) {
            if (!constantTimeEqualsHex(candidateHash, entry.hostSecretHash)) {
                return AttachResult.Err(4003, "Invalid device host secret — claim device first")
            }
            if (entry.activeSession != null) {
                return AttachResult.Err(4009, "Device is already sharing in another tab")
            }
            entry.activeSession = session
            entry.roots = sanitizeRoots(roots)
            entry.lastSeenAtMs = System.currentTimeMillis()
        }
        bumpRevision()
        return AttachResult.Ok
    }

    fun updateHostRoots(deviceId: String, session: RemoteHostSession, roots: List<String>) {
        val entry = entries[deviceId] ?: return
        synchronized(entry) {
            if (entry.activeSession !== session) return
            entry.roots = sanitizeRoots(roots)
            entry.lastSeenAtMs = System.currentTimeMillis()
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
        val detached = synchronized(entry) {
            if (entry.activeSession !== session) return@synchronized false
            entry.activeSession = null
            entry.roots = emptyList()
            entry.lastSeenAtMs = System.currentTimeMillis()
            true
        }
        if (detached) {
            bumpRevision()
        }
    }

    fun getActiveSession(deviceId: String): RemoteHostSession? {
        if (deviceId == PHONE_DEVICE_ID || !isValidDeviceId(deviceId)) return null
        return entries[deviceId]?.activeSession
    }

    fun closeAllSessions() {
        val active = entries.values.mapNotNull { entry ->
            synchronized(entry) {
                val s = entry.activeSession
                entry.activeSession = null
                entry.roots = emptyList()
                s
            }
        }
        active.forEach { runCatching { it.close() } }
        bumpRevision()
    }

    private fun toSnapshot(e: DeviceEntry): DeviceTabSnapshot = DeviceTabSnapshot(
        id = e.id,
        name = e.name,
        kind = e.kind,
        online = e.activeSession != null,
        roots = e.roots,
        createdAtMs = e.createdAtMs,
        lastSeenAtMs = e.lastSeenAtMs,
    )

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
        val list = rootObj["devices"] as? List<*> ?: return
        list.forEach { item ->
            val map = item as? Map<*, *> ?: return@forEach
            val id = map["id"] as? String ?: return@forEach
            val name = map["name"] as? String ?: return@forEach
            val hash = map["secretHash"] as? String ?: return@forEach
            if (!isValidDeviceId(id) || id == PHONE_DEVICE_ID || name.isBlank() || hash.length != 64) return@forEach
            val createdAt = (map["createdAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
            entries[id] = DeviceEntry(
                id = id,
                name = sanitizeDisplayName(name).ifBlank { "Device" },
                kind = "browser",
                hostSecretHash = hash,
                createdAtMs = createdAt,
                lastSeenAtMs = createdAt,
            )
        }
        notifyCounts()
    }

    @Synchronized
    private fun saveToDisk() {
        val file = persistFile ?: return
        val items = entries.values
            .sortedBy { it.createdAtMs }
            .map { e ->
                MiniJson.obj(
                    "id" to e.id,
                    "name" to e.name,
                    "kind" to e.kind,
                    "secretHash" to e.hostSecretHash,
                    "createdAt" to e.createdAtMs,
                )
            }
        val payload = MiniJson.obj("devices" to MiniJson.RawJson(MiniJson.arr(items)))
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
