package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.dataStore by preferencesDataStore(name = "steeldrop_prefs")

data class SafFolderRef(
    val id: String,
    val name: String,
    val uriString: String,
)

data class SharedEntryRef(
    val id: String,
    val parentPath: String = "/",
    val name: String,
    val uriString: String,
    val isDirectory: Boolean,
    val size: Long = 0L,
    val mimeType: String = "",
)

data class AppSettings(
    val port: Int = 8443,
    val rotatePortOnStart: Boolean = true,
    val encryptionEnabled: Boolean = true,
    val passcodeEnabled: Boolean = false,
    val passcode: String = "2026",
    val includeQuickShare: Boolean = true,
    val themeMode: String = "system",
    val safFolders: List<SafFolderRef> = emptyList(),
    val sharedEntries: List<SharedEntryRef> = emptyList(),
    val excludedPaths: Set<String> = emptySet(),
)

class AppPreferences(private val context: Context) {

    private object Keys {
        val PORT = intPreferencesKey("server_port")
        val ROTATE_PORT_ON_START = booleanPreferencesKey("rotate_port_on_start")
        val ENCRYPTION_ENABLED = booleanPreferencesKey("encryption_enabled")
        val PASSCODE_ENABLED = booleanPreferencesKey("passcode_enabled")
        val PASSCODE = stringPreferencesKey("passcode")
        val INCLUDE_QUICK_SHARE = booleanPreferencesKey("include_quick_share")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val SAF_FOLDERS_JSON = stringPreferencesKey("saf_folders_json")
        val SHARED_ENTRIES_JSON = stringPreferencesKey("shared_entries_json")
        val EXCLUDED_PATHS_JSON = stringPreferencesKey("excluded_paths_json")
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        val rawTheme = prefs[Keys.THEME_MODE] ?: "system"
        val normalizedTheme = when (rawTheme) {
            "light", "dark", "system" -> rawTheme
            else -> "system"
        }
        AppSettings(
            port = prefs[Keys.PORT] ?: 8443,
            rotatePortOnStart = prefs[Keys.ROTATE_PORT_ON_START] ?: true,
            encryptionEnabled = prefs[Keys.ENCRYPTION_ENABLED] ?: true,
            passcodeEnabled = prefs[Keys.PASSCODE_ENABLED] ?: false,
            passcode = prefs[Keys.PASSCODE] ?: "2026",
            includeQuickShare = prefs[Keys.INCLUDE_QUICK_SHARE] ?: true,
            themeMode = normalizedTheme,
            safFolders = decodeSafFolders(prefs[Keys.SAF_FOLDERS_JSON]),
            sharedEntries = decodeSharedEntries(prefs[Keys.SHARED_ENTRIES_JSON]),
            excludedPaths = decodeExcludedPaths(prefs[Keys.EXCLUDED_PATHS_JSON]),
        )
    }

    suspend fun setPort(port: Int) {
        val valid = port.coerceIn(1024, 65535)
        context.dataStore.edit { it[Keys.PORT] = valid }
    }

    suspend fun setRotatePortOnStart(rotate: Boolean) {
        context.dataStore.edit { it[Keys.ROTATE_PORT_ON_START] = rotate }
    }

    suspend fun setEncryptionEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ENCRYPTION_ENABLED] = enabled
            // Swap default port cleanly if still on standard defaults
            val currentPort = prefs[Keys.PORT] ?: 8443
            if (enabled && currentPort == 8080) prefs[Keys.PORT] = 8443
            if (!enabled && currentPort == 8443) prefs[Keys.PORT] = 8080
        }
    }

    suspend fun setPasscodeConfig(enabled: Boolean, passcode: String) {
        val sanitized = passcode.filter { it.isDigit() || it.isLetter() }.take(16).ifEmpty { "2026" }
        context.dataStore.edit {
            it[Keys.PASSCODE_ENABLED] = enabled
            it[Keys.PASSCODE] = sanitized
        }
    }

    suspend fun setIncludeQuickShare(include: Boolean) {
        context.dataStore.edit { it[Keys.INCLUDE_QUICK_SHARE] = include }
    }

    suspend fun setThemeMode(mode: String) {
        val normalized = when (mode.lowercase()) {
            "light", "dark", "system" -> mode.lowercase()
            else -> "system"
        }
        context.dataStore.edit { it[Keys.THEME_MODE] = normalized }
    }

    suspend fun addSafFolder(folder: SafFolderRef) {
        context.dataStore.edit { prefs ->
            val current = decodeSafFolders(prefs[Keys.SAF_FOLDERS_JSON]).toMutableList()
            if (current.none { it.uriString == folder.uriString }) {
                current.add(folder)
                prefs[Keys.SAF_FOLDERS_JSON] = encodeSafFolders(current)
            }
            val excluded = decodeExcludedPaths(prefs[Keys.EXCLUDED_PATHS_JSON]).toMutableSet()
            val vPath = "/${folder.name}"
            if (excluded.removeAll { it == vPath || it.startsWith("$vPath/") }) {
                prefs[Keys.EXCLUDED_PATHS_JSON] = encodeExcludedPaths(excluded)
            }
        }
    }

    suspend fun removeSafFolder(id: String) {
        context.dataStore.edit { prefs ->
            val updatedLegacy = decodeSafFolders(prefs[Keys.SAF_FOLDERS_JSON]).filterNot { it.id == id }
            prefs[Keys.SAF_FOLDERS_JSON] = encodeSafFolders(updatedLegacy)
            val updatedShared = decodeSharedEntries(prefs[Keys.SHARED_ENTRIES_JSON]).filterNot { it.id == id }
            prefs[Keys.SHARED_ENTRIES_JSON] = encodeSharedEntries(updatedShared)
        }
    }

    suspend fun addSharedEntry(entry: SharedEntryRef) {
        context.dataStore.edit { prefs ->
            val current = decodeSharedEntries(prefs[Keys.SHARED_ENTRIES_JSON]).toMutableList()
            val sameSlot = current.indexOfFirst {
                it.parentPath == entry.parentPath && it.uriString == entry.uriString
            }
            if (sameSlot >= 0) {
                current[sameSlot] = entry
            } else {
                current.add(entry)
            }
            prefs[Keys.SHARED_ENTRIES_JSON] = encodeSharedEntries(current)

            val fullPath = if (entry.parentPath == "/") "/${entry.name}" else "${entry.parentPath}/${entry.name}"
            val excluded = decodeExcludedPaths(prefs[Keys.EXCLUDED_PATHS_JSON]).toMutableSet()
            if (excluded.removeAll { it == fullPath || it.startsWith("$fullPath/") }) {
                prefs[Keys.EXCLUDED_PATHS_JSON] = encodeExcludedPaths(excluded)
            }
        }
    }

    suspend fun removeSharedEntry(id: String) {
        context.dataStore.edit { prefs ->
            val updated = decodeSharedEntries(prefs[Keys.SHARED_ENTRIES_JSON]).filterNot { it.id == id }
            prefs[Keys.SHARED_ENTRIES_JSON] = encodeSharedEntries(updated)
            val updatedLegacy = decodeSafFolders(prefs[Keys.SAF_FOLDERS_JSON]).filterNot { it.id == id }
            prefs[Keys.SAF_FOLDERS_JSON] = encodeSafFolders(updatedLegacy)
        }
    }

    suspend fun addExcludedPath(virtualPath: String) {
        context.dataStore.edit { prefs ->
            val excluded = decodeExcludedPaths(prefs[Keys.EXCLUDED_PATHS_JSON]).toMutableSet()
            excluded.add(virtualPath)
            prefs[Keys.EXCLUDED_PATHS_JSON] = encodeExcludedPaths(excluded)
        }
    }

    private fun decodeSafFolders(json: String?): List<SafFolderRef> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            List(arr.length()) { idx ->
                val obj = arr.getJSONObject(idx)
                SafFolderRef(
                    id = obj.getString("id"),
                    name = obj.getString("name"),
                    uriString = obj.getString("uri"),
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeSafFolders(folders: List<SafFolderRef>): String {
        val arr = JSONArray()
        folders.forEach { folder ->
            arr.put(
                JSONObject().apply {
                    put("id", folder.id)
                    put("name", folder.name)
                    put("uri", folder.uriString)
                }
            )
        }
        return arr.toString()
    }

    private fun decodeSharedEntries(json: String?): List<SharedEntryRef> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            List(arr.length()) { idx ->
                val obj = arr.getJSONObject(idx)
                SharedEntryRef(
                    id = obj.getString("id"),
                    parentPath = obj.optString("parentPath", "/").ifBlank { "/" },
                    name = obj.getString("name"),
                    uriString = obj.getString("uri"),
                    isDirectory = obj.optBoolean("isDirectory", true),
                    size = obj.optLong("size", 0L),
                    mimeType = obj.optString("mimeType", ""),
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeSharedEntries(entries: List<SharedEntryRef>): String {
        val arr = JSONArray()
        entries.forEach { entry ->
            arr.put(
                JSONObject().apply {
                    put("id", entry.id)
                    put("parentPath", entry.parentPath)
                    put("name", entry.name)
                    put("uri", entry.uriString)
                    put("isDirectory", entry.isDirectory)
                    put("size", entry.size)
                    put("mimeType", entry.mimeType)
                }
            )
        }
        return arr.toString()
    }

    private fun decodeExcludedPaths(json: String?): Set<String> {
        if (json.isNullOrBlank()) return emptySet()
        return runCatching {
            val arr = JSONArray(json)
            buildSet {
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i)
                    if (s.isNotBlank()) add(s)
                }
            }
        }.getOrDefault(emptySet())
    }

    private fun encodeExcludedPaths(paths: Set<String>): String {
        val arr = JSONArray()
        paths.sorted().forEach { arr.put(it) }
        return arr.toString()
    }
}
