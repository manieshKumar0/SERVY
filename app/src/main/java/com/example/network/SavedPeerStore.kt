package com.example.network

import com.example.server.MiniJson
import java.io.File
import java.util.Locale
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

data class SavedPeerBookmark(
    val id: String,
    val displayName: String,
    val host: String,
    val port: Int,
    val encrypted: Boolean,
    val pinnedFingerprintHex: String? = null,
    val readOnly: Boolean = true,
    val pinRequired: Boolean = false,
    val lastConnectedAtMs: Long = System.currentTimeMillis(),
) {
    val baseUrl: String
        get() {
            val scheme = if (encrypted) "https" else "http"
            val h = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
            return "$scheme://$h:$port"
        }

    val formattedFingerprintShort: String?
        get() = pinnedFingerprintHex?.takeIf { it.length >= 8 }?.take(8)?.uppercase(Locale.US)

    fun toJsonObj(): String = MiniJson.obj(
        "id" to id,
        "displayName" to displayName,
        "host" to host,
        "port" to port,
        "encrypted" to encrypted,
        "pinnedFingerprintHex" to (pinnedFingerprintHex ?: ""),
        "readOnly" to readOnly,
        "pinRequired" to pinRequired,
        "lastConnectedAtMs" to lastConnectedAtMs,
    )

    companion object {
        fun makeId(host: String, port: Int, encrypted: Boolean): String =
            "${if (encrypted) "https" else "http"}://${host.trim().lowercase(Locale.US)}:$port"
    }
}

/**
 * Thread-safe, disk-backed bookmark store for trusted LAN Servy peer hubs.
 * Stores non-secret peer endpoints, custom aliases, and TOFU TLS SHA-256 certificate pins
 * (never session cookies or PINs) so devices can reconnect in one tap with strict cert pinning.
 */
class SavedPeerStore(
    private val persistFile: File? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val lock = ReentrantLock()
    private val peers = LinkedHashMap<String, SavedPeerBookmark>()

    init {
        loadFromDisk()
    }

    fun list(): List<SavedPeerBookmark> = lock.withLock {
        peers.values.sortedByDescending { it.lastConnectedAtMs }
    }

    fun get(id: String): SavedPeerBookmark? = lock.withLock { peers[id] }

    fun findPinnedFingerprint(host: String, port: Int): String? = lock.withLock {
        val id = SavedPeerBookmark.makeId(host, port, encrypted = true)
        peers[id]?.pinnedFingerprintHex?.takeIf { it.isNotBlank() }
    }

    fun upsert(
        displayName: String,
        host: String,
        port: Int,
        encrypted: Boolean,
        pinnedFingerprintHex: String?,
        readOnly: Boolean,
        pinRequired: Boolean,
    ): SavedPeerBookmark = lock.withLock {
        val cleanHost = host.trim()
        val id = SavedPeerBookmark.makeId(cleanHost, port, encrypted)
        val existing = peers[id]
        val resolvedName = when {
            existing != null && existing.displayName.isNotBlank() &&
                existing.displayName != "${existing.host}:${existing.port}" &&
                displayName == "$cleanHost:$port" -> existing.displayName
            displayName.isNotBlank() -> displayName.trim().take(64)
            else -> "$cleanHost:$port"
        }
        val record = SavedPeerBookmark(
            id = id,
            displayName = resolvedName,
            host = cleanHost,
            port = port,
            encrypted = encrypted,
            pinnedFingerprintHex = if (encrypted) {
                pinnedFingerprintHex?.lowercase(Locale.US)?.takeIf { it.isNotBlank() }
                    ?: existing?.pinnedFingerprintHex
            } else {
                null
            },
            readOnly = readOnly,
            pinRequired = pinRequired,
            lastConnectedAtMs = clockMs(),
        )
        peers.remove(id)
        peers[id] = record
        while (peers.size > MAX_BOOKMARKS) {
            val oldestKey = peers.entries.minByOrNull { it.value.lastConnectedAtMs }?.key ?: break
            peers.remove(oldestKey)
        }
        saveToDiskLocked()
        record
    }

    fun rename(id: String, newName: String): SavedPeerBookmark? = lock.withLock {
        val existing = peers[id] ?: return@withLock null
        val cleaned = newName.trim().take(64)
        if (cleaned.isEmpty()) return@withLock existing
        val updated = existing.copy(displayName = cleaned)
        peers[id] = updated
        saveToDiskLocked()
        updated
    }

    fun remove(id: String): SavedPeerBookmark? = lock.withLock {
        val removed = peers.remove(id)
        if (removed != null) saveToDiskLocked()
        removed
    }

    private fun loadFromDisk() = lock.withLock {
        val file = persistFile ?: return@withLock
        if (!file.exists() || !file.isFile) return@withLock
        runCatching {
            val text = file.readText(Charsets.UTF_8)
            if (text.isBlank()) return@withLock
            val root = MiniJson.parseObject(text)
            val arr = root["peers"] as? List<*> ?: return@withLock
            peers.clear()
            for (raw in arr) {
                val obj = raw as? Map<*, *> ?: continue
                val host = (obj["host"] as? String)?.trim().orEmpty()
                val port = (obj["port"] as? Number)?.toInt() ?: 0
                if (host.isEmpty() || port !in 1..65535) continue
                val encrypted = obj["encrypted"] as? Boolean ?: false
                val id = (obj["id"] as? String)?.takeIf { it.isNotBlank() }
                    ?: SavedPeerBookmark.makeId(host, port, encrypted)
                val fp = (obj["pinnedFingerprintHex"] as? String)?.trim()?.lowercase(Locale.US)
                    ?.takeIf { it.isNotBlank() }
                val displayName = (obj["displayName"] as? String)?.trim()
                    ?.takeIf { it.isNotBlank() } ?: "$host:$port"
                peers[id] = SavedPeerBookmark(
                    id = id,
                    displayName = displayName,
                    host = host,
                    port = port,
                    encrypted = encrypted,
                    pinnedFingerprintHex = if (encrypted) fp else null,
                    readOnly = obj["readOnly"] as? Boolean ?: true,
                    pinRequired = obj["pinRequired"] as? Boolean ?: false,
                    lastConnectedAtMs = (obj["lastConnectedAtMs"] as? Number)?.toLong() ?: 0L,
                )
            }
        }
    }

    private fun saveToDiskLocked() {
        val file = persistFile ?: return
        runCatching {
            file.parentFile?.mkdirs()
            val ordered = peers.values.sortedByDescending { it.lastConnectedAtMs }
            val json = MiniJson.obj(
                "version" to 1,
                "peers" to MiniJson.RawJson(MiniJson.arr(ordered.map { it.toJsonObj() })),
            )
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(json, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(json, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    companion object {
        const val MAX_BOOKMARKS = 40
    }
}
