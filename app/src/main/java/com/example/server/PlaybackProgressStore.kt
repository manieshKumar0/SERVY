package com.example.server

import java.io.File
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

data class PlaybackProgressRecord(
    val deviceId: String,
    val path: String,
    val size: Long,
    val fileName: String,
    val positionSec: Double,
    val durationSec: Double,
    val updatedAtMs: Long,
) {
    fun key(): String = makeKey(deviceId, path, size)

    fun toJsonObj(): String = MiniJson.obj(
        "deviceId" to deviceId,
        "path" to path,
        "size" to size,
        "fileName" to fileName,
        "positionSec" to positionSec,
        "durationSec" to durationSec,
        "updatedAtMs" to updatedAtMs,
    )

    companion object {
        fun makeKey(deviceId: String, path: String, size: Long): String = "$deviceId|$path|$size"
    }
}

data class PlaybackProgressUpsertResult(
    val saved: Boolean,
    val cleared: Boolean,
    val item: PlaybackProgressRecord?,
)

/**
 * Thread-safe, disk-backed playback progress store for Servy's Continue Watching & Resume engine.
 * Keyed strictly by (deviceId, normalizedPath, fileSize) so files replaced at the same path
 * with different byte lengths never inherit stale seek offsets.
 */
class PlaybackProgressStore(
    private val persistFile: File? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val lock = ReentrantLock()
    private val entries = LinkedHashMap<String, PlaybackProgressRecord>()

    init {
        loadFromDisk()
    }

    fun upsert(
        deviceId: String,
        normalizedPath: String,
        size: Long,
        fileName: String,
        positionSec: Double,
        durationSec: Double,
        explicitClear: Boolean = false,
    ): PlaybackProgressUpsertResult = lock.withLock {
        val cleanSize = size.coerceAtLeast(0L)
        val cleanPos = if (positionSec.isFinite() && positionSec >= 0.0) positionSec else 0.0
        val cleanDur = if (durationSec.isFinite() && durationSec >= 0.0) durationSec else 0.0
        val targetKey = PlaybackProgressRecord.makeKey(deviceId, normalizedPath, cleanSize)

        val completed = cleanDur > 0.0 && (
            (cleanPos / cleanDur) >= COMPLETION_RATIO ||
                (cleanDur - cleanPos) <= COMPLETION_REMAINING_SEC
            )

        // Prune any older-size entries for the exact same (deviceId, path)
        val iter = entries.entries.iterator()
        var removedAny = false
        while (iter.hasNext()) {
            val e = iter.next().value
            if (e.deviceId == deviceId && e.path == normalizedPath && (e.size != cleanSize || explicitClear || completed || cleanPos < MIN_SAVE_POSITION_SEC)) {
                iter.remove()
                removedAny = true
            }
        }

        if (explicitClear || completed || cleanPos < MIN_SAVE_POSITION_SEC) {
            if (removedAny) persistToDiskLocked()
            return@withLock PlaybackProgressUpsertResult(saved = false, cleared = true, item = null)
        }

        val safeName = fileName.trim()
            .ifBlank { normalizedPath.substringAfterLast('/') }
            .ifBlank { "Video" }
            .take(MAX_FILENAME_LEN)
        val record = PlaybackProgressRecord(
            deviceId = deviceId,
            path = normalizedPath,
            size = cleanSize,
            fileName = safeName,
            positionSec = kotlin.math.round(cleanPos * 10.0) / 10.0,
            durationSec = kotlin.math.round(cleanDur * 10.0) / 10.0,
            updatedAtMs = clockMs(),
        )
        entries.remove(targetKey)
        entries[targetKey] = record
        trimToMaxEntriesLocked()
        persistToDiskLocked()
        PlaybackProgressUpsertResult(saved = true, cleared = false, item = record)
    }

    fun getExact(deviceId: String, normalizedPath: String, size: Long? = null): PlaybackProgressRecord? = lock.withLock {
        if (size != null && size >= 0L) {
            entries[PlaybackProgressRecord.makeKey(deviceId, normalizedPath, size)]
        } else {
            entries.values
                .filter { it.deviceId == deviceId && it.path == normalizedPath }
                .maxByOrNull { it.updatedAtMs }
        }
    }

    fun list(deviceId: String? = null, limit: Int = DEFAULT_LIST_LIMIT): List<PlaybackProgressRecord> = lock.withLock {
        val safeLimit = limit.coerceIn(1, MAX_ENTRIES)
        entries.values
            .asSequence()
            .filter { deviceId == null || it.deviceId == deviceId }
            .sortedByDescending { it.updatedAtMs }
            .take(safeLimit)
            .toList()
    }

    fun delete(deviceId: String, normalizedPath: String, size: Long? = null): Int = lock.withLock {
        var removed = 0
        val iter = entries.entries.iterator()
        while (iter.hasNext()) {
            val e = iter.next().value
            if (e.deviceId == deviceId && e.path == normalizedPath && (size == null || e.size == size)) {
                iter.remove()
                removed++
            }
        }
        if (removed > 0) {
            persistToDiskLocked()
        }
        removed
    }

    fun clearDevice(deviceId: String): Int = lock.withLock {
        var removed = 0
        val iter = entries.entries.iterator()
        while (iter.hasNext()) {
            if (iter.next().value.deviceId == deviceId) {
                iter.remove()
                removed++
            }
        }
        if (removed > 0) {
            persistToDiskLocked()
        }
        removed
    }

    private fun trimToMaxEntriesLocked() {
        if (entries.size <= MAX_ENTRIES) return
        val sortedKeys = entries.values
            .sortedBy { it.updatedAtMs }
            .take(entries.size - MAX_ENTRIES)
            .map { it.key() }
        for (k in sortedKeys) {
            entries.remove(k)
        }
    }

    private fun loadFromDisk() {
        val file = persistFile ?: return
        if (!file.exists() || !file.isFile) return
        runCatching {
            val raw = file.readText(Charsets.UTF_8)
            if (raw.isBlank()) return
            val root = MiniJson.parseObject(raw)
            val rawItems = root["items"] as? List<*> ?: return
            lock.withLock {
                entries.clear()
                for (node in rawItems) {
                    val map = node as? Map<*, *> ?: continue
                    val deviceId = (map["deviceId"] as? String)?.trim().orEmpty()
                    val path = (map["path"] as? String)?.trim().orEmpty()
                    val size = (map["size"] as? Number)?.toLong() ?: continue
                    val fileName = (map["fileName"] as? String)?.trim().orEmpty()
                    val pos = (map["positionSec"] as? Number)?.toDouble() ?: continue
                    val dur = (map["durationSec"] as? Number)?.toDouble() ?: 0.0
                    val updatedAt = (map["updatedAtMs"] as? Number)?.toLong() ?: 0L
                    if (deviceId.isEmpty() || !path.startsWith("/") || path == "/" || size < 0L) continue
                    if (!pos.isFinite() || pos < MIN_SAVE_POSITION_SEC || !dur.isFinite() || dur < 0.0) continue
                    val rec = PlaybackProgressRecord(
                        deviceId = deviceId,
                        path = path,
                        size = size,
                        fileName = fileName.ifBlank { path.substringAfterLast('/') }.take(MAX_FILENAME_LEN),
                        positionSec = pos,
                        durationSec = dur,
                        updatedAtMs = updatedAt,
                    )
                    entries[rec.key()] = rec
                }
                trimToMaxEntriesLocked()
            }
        }
    }

    private fun persistToDiskLocked() {
        val file = persistFile ?: return
        runCatching {
            file.parentFile?.mkdirs()
            val ordered = entries.values.sortedByDescending { it.updatedAtMs }
            val payload = MiniJson.obj(
                "version" to 1,
                "items" to MiniJson.RawJson(MiniJson.arr(ordered.map { it.toJsonObj() })),
            )
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(payload, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(payload, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    companion object {
        const val MAX_ENTRIES = 200
        const val DEFAULT_LIST_LIMIT = 24
        const val MIN_SAVE_POSITION_SEC = 5.0
        const val COMPLETION_RATIO = 0.95
        const val COMPLETION_REMAINING_SEC = 15.0
        private const val MAX_FILENAME_LEN = 240
    }
}
