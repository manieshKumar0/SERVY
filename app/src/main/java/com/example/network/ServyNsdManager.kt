package com.example.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URI
import java.util.ArrayDeque
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class DiscoveredServyPeer(
    val serviceName: String,
    val instanceId: String,
    val displayName: String,
    val host: String,
    val port: Int,
    val encrypted: Boolean,
    val pinRequired: Boolean,
    val readOnly: Boolean,
    val advertisedFingerprintHex: String?,
    val version: String,
) {
    val scheme: String get() = if (encrypted) "https" else "http"

    val baseUrl: String
        get() {
            val formattedHost = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
            return "$scheme://$formattedHost:$port"
        }

    val stableKey: String get() = "${host.lowercase(Locale.US)}:$port"
}

data class ParsedManualTarget(
    val baseUrl: String,
    val scheme: String,
    val host: String,
    val port: Int,
    val qrToken: String?,
)

/**
 * Pure-Kotlin mDNS TXT record encoder/decoder, peer filter, and manual URL/QR parser.
 */
object NsdPeerParser {
    const val SERVICE_TYPE = "_servy._tcp."
    private val HEX64_REGEX = Regex("^[0-9a-f]{64}$")

    fun normalizeFingerprintHex(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.replace(":", "").replace(" ", "").trim().lowercase(Locale.US)
        return if (HEX64_REGEX.matches(cleaned)) cleaned else null
    }

    fun formatFingerprintColon(hex64: String): String {
        val norm = normalizeFingerprintHex(hex64) ?: return hex64
        return norm.uppercase(Locale.US).chunked(2).joinToString(":")
    }

    fun sanitizeServiceName(rawName: String): String {
        val cleaned = buildString {
            for (ch in rawName) {
                if (ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch == ' ' || ch == '-' || ch == '_') {
                    append(ch)
                }
            }
        }.trim().replace(Regex("\\s+"), " ")
        return cleaned.ifBlank { "Servy" }.take(36)
    }

    fun buildTxtAttributes(
        deviceName: String,
        instanceId: String,
        encrypted: Boolean,
        pinRequired: Boolean,
        readOnly: Boolean,
        certFingerprint: String?,
        version: String,
    ): Map<String, String> {
        val cleanName = deviceName.trim().filter { it.code >= 0x20 }.take(28).ifBlank { "Android" }
        val map = linkedMapOf(
            "app" to "Servy",
            "v" to version.trim().take(12).ifBlank { "1.3.0" },
            "id" to instanceId.take(24),
            "name" to cleanName,
            "tls" to if (encrypted) "1" else "0",
            "pin" to if (pinRequired) "1" else "0",
            "ro" to if (readOnly) "1" else "0",
        )
        val fpHex = if (encrypted) normalizeFingerprintHex(certFingerprint) else null
        if (fpHex != null) {
            map["fp"] = fpHex
        }
        return map
    }

    fun decodeTxtAttributes(
        rawAttributes: Map<String, ByteArray?>,
        serviceName: String,
        host: String,
        port: Int,
    ): DiscoveredServyPeer? {
        val trimmedHost = host.substringBefore('%').trim()
        if (trimmedHost.isBlank() || port !in 1..65535) return null

        val attrs = HashMap<String, String>(rawAttributes.size)
        for ((k, v) in rawAttributes) {
            if (v != null) {
                attrs[k.lowercase(Locale.US)] = String(v, Charsets.UTF_8).trim()
            }
        }
        val appTag = attrs["app"]
        if (appTag != null && !appTag.equals("Servy", ignoreCase = true)) {
            return null
        }

        val displayName = attrs["name"]?.takeIf { it.isNotBlank() }
            ?: serviceName.removePrefix("Servy (").removeSuffix(")").takeIf { it.isNotBlank() }
            ?: "Servy Device"

        val tlsFlag = attrs["tls"]
        val encrypted = when (tlsFlag) {
            "0", "false" -> false
            "1", "true" -> true
            else -> port != 8080 && port != 80
        }
        val pinRequired = attrs["pin"]?.let { it == "1" || it.equals("true", ignoreCase = true) } ?: true
        val readOnly = attrs["ro"]?.let { it == "1" || it.equals("true", ignoreCase = true) } ?: true
        val fpHex = normalizeFingerprintHex(attrs["fp"])
        val instanceId = attrs["id"].orEmpty()
        val version = attrs["v"].orEmpty()

        return DiscoveredServyPeer(
            serviceName = serviceName,
            instanceId = instanceId,
            displayName = displayName,
            host = trimmedHost,
            port = port,
            encrypted = encrypted,
            pinRequired = pinRequired,
            readOnly = readOnly,
            advertisedFingerprintHex = fpHex,
            version = version,
        )
    }

    fun isSelfServer(
        peer: DiscoveredServyPeer,
        localInstanceId: String?,
        localRunningPort: Int?,
        localIps: Set<String>,
    ): Boolean {
        if (!localInstanceId.isNullOrBlank() && peer.instanceId.isNotBlank() && peer.instanceId == localInstanceId) {
            return true
        }
        if (localRunningPort != null && peer.port == localRunningPort) {
            val peerHost = peer.host.substringBefore('%')
            if (peerHost == "127.0.0.1" || peerHost == "::1" || peerHost in localIps) {
                return true
            }
        }
        return false
    }

    fun parseManualConnectInput(rawInput: String, defaultHttps: Boolean = true): Result<ParsedManualTarget> {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) {
            return Result.failure(IllegalArgumentException("Enter a Servy IP address or URL"))
        }
        val lower = trimmed.lowercase(Locale.US)
        if (lower.startsWith("javascript:") || lower.startsWith("file:") || lower.startsWith("data:") || lower.startsWith("content:")) {
            return Result.failure(IllegalArgumentException("Only http:// or https:// Servy addresses are supported"))
        }
        val hasExplicitScheme = lower.startsWith("http://") || lower.startsWith("https://")
        if (!hasExplicitScheme && trimmed.contains("://")) {
            return Result.failure(IllegalArgumentException("Only http:// or https:// Servy addresses are supported"))
        }

        val guessScheme = if (hasExplicitScheme) {
            if (lower.startsWith("https://")) "https" else "http"
        } else {
            // Bare IP:port — default HTTPS unless port 80 or 8080 explicitly specified
            val portCandidate = trimmed.substringBefore('/').substringBefore('?').substringBefore('#')
                .substringAfterLast(':', "").toIntOrNull()
            when {
                portCandidate == 80 || portCandidate == 8080 -> "http"
                defaultHttps -> "https"
                else -> "http"
            }
        }
        val uriText = if (hasExplicitScheme) trimmed else "$guessScheme://$trimmed"
        val uri = runCatching { URI(uriText) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Invalid server address"))
        val scheme = uri.scheme?.lowercase(Locale.US)
        if (scheme != "http" && scheme != "https") {
            return Result.failure(IllegalArgumentException("Only http:// or https:// Servy addresses are supported"))
        }
        val rawHost = uri.host?.trim()?.takeIf { it.isNotEmpty() }
            ?: return Result.failure(IllegalArgumentException("Missing host or IP address"))
        val cleanHost = rawHost.removePrefix("[").removeSuffix("]").substringBefore('%')
        val port = when {
            uri.port in 1..65535 -> uri.port
            uri.port == -1 -> if (scheme == "https") 8443 else 8080
            else -> return Result.failure(IllegalArgumentException("Invalid port number"))
        }

        var qrToken: String? = null
        val fragment = uri.rawFragment.orEmpty()
        if (fragment.startsWith("s=")) {
            qrToken = fragment.removePrefix("s=").substringBefore('&').trim().takeIf { it.isNotEmpty() }
        }
        if (qrToken == null) {
            val query = uri.rawQuery.orEmpty()
            for (pair in query.split('&')) {
                if (pair.startsWith("t=")) {
                    qrToken = pair.removePrefix("t=").trim().takeIf { it.isNotEmpty() }
                    break
                }
            }
        }

        val hostForUrl = if (cleanHost.contains(':')) "[$cleanHost]" else cleanHost
        val baseUrl = "$scheme://$hostForUrl:$port"
        return Result.success(
            ParsedManualTarget(
                baseUrl = baseUrl,
                scheme = scheme,
                host = cleanHost,
                port = port,
                qrToken = qrToken,
            )
        )
    }
}

/**
 * Registers the local Servy HTTP/HTTPS server via Android NsdManager (_servy._tcp.)
 * so other Servy devices on the same Wi-Fi/Hotspot can discover it automatically.
 */
class ServyNsdAdvertiser(context: Context) {
    private val appContext = context.applicationContext
    private val nsdManager: NsdManager? = runCatching {
        appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    }.getOrNull()

    val instanceId: String = UUID.randomUUID().toString().replace("-", "").take(12)

    private val lock = Any()
    private var activeListener: NsdManager.RegistrationListener? = null
    private var isRegistered = false
    private var isRegistering = false
    private var pendingUnregister = false

    fun register(
        port: Int,
        deviceName: String,
        encrypted: Boolean,
        pinRequired: Boolean,
        readOnly: Boolean,
        certFingerprint: String?,
        version: String,
    ) {
        val manager = nsdManager ?: return
        if (port !in 1..65535) return
        unregister()

        val attrs = NsdPeerParser.buildTxtAttributes(
            deviceName = deviceName,
            instanceId = instanceId,
            encrypted = encrypted,
            pinRequired = pinRequired,
            readOnly = readOnly,
            certFingerprint = certFingerprint,
            version = version,
        )
        val serviceName = NsdPeerParser.sanitizeServiceName("Servy $deviceName")
        val serviceInfo = NsdServiceInfo().apply {
            this.serviceName = serviceName
            this.serviceType = NsdPeerParser.SERVICE_TYPE
            this.port = port
            attrs.forEach { (k, v) ->
                runCatching { setAttribute(k, v) }
            }
        }

        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(registeredInfo: NsdServiceInfo) {
                var shouldUnregisterNow = false
                synchronized(lock) {
                    if (activeListener !== this) return
                    isRegistering = false
                    isRegistered = true
                    if (pendingUnregister) {
                        pendingUnregister = false
                        shouldUnregisterNow = true
                    }
                }
                if (shouldUnregisterNow) {
                    unregister()
                }
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                synchronized(lock) {
                    if (activeListener === this) {
                        activeListener = null
                        isRegistering = false
                        isRegistered = false
                        pendingUnregister = false
                    }
                }
            }

            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
                synchronized(lock) {
                    if (activeListener === this) {
                        activeListener = null
                        isRegistering = false
                        isRegistered = false
                        pendingUnregister = false
                    }
                }
            }

            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                synchronized(lock) {
                    if (activeListener === this) {
                        activeListener = null
                        isRegistering = false
                        isRegistered = false
                        pendingUnregister = false
                    }
                }
            }
        }

        synchronized(lock) {
            activeListener = listener
            isRegistering = true
            isRegistered = false
            pendingUnregister = false
        }

        runCatching {
            manager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            synchronized(lock) {
                if (activeListener === listener) {
                    activeListener = null
                    isRegistering = false
                    isRegistered = false
                    pendingUnregister = false
                }
            }
        }
    }

    fun unregister() {
        val manager = nsdManager ?: return
        val toUnregister: NsdManager.RegistrationListener?
        synchronized(lock) {
            val cur = activeListener ?: return
            if (isRegistering) {
                pendingUnregister = true
                return
            }
            if (!isRegistered) {
                activeListener = null
                return
            }
            toUnregister = cur
            isRegistered = false
            activeListener = null
        }
        if (toUnregister != null) {
            runCatching { manager.unregisterService(toUnregister) }
        }
    }
}

/**
 * Discovers nearby `_servy._tcp.` LAN services while the user views Nearby Servy.
 * Acquires [WifiManager.MulticastLock] only during active scanning and cleanly releases it on stop.
 */
class ServyNsdDiscovery(
    context: Context,
    private val selfFilterProvider: () -> SelfFilterInfo,
) {
    data class SelfFilterInfo(
        val localInstanceId: String?,
        val localRunningPort: Int?,
        val localIps: Set<String>,
    )

    private val appContext = context.applicationContext
    private val nsdManager: NsdManager? = runCatching {
        appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    }.getOrNull()
    private val wifiManager: WifiManager? = runCatching {
        appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    }.getOrNull()

    private val _peers = MutableStateFlow<List<DiscoveredServyPeer>>(emptyList())
    val peers: StateFlow<List<DiscoveredServyPeer>> = _peers.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _scanError = MutableStateFlow<String?>(null)
    val scanError: StateFlow<String?> = _scanError.asStateFlow()

    private val lock = Any()
    private var multicastLock: WifiManager.MulticastLock? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private val peersByServiceName = LinkedHashMap<String, DiscoveredServyPeer>()

    // API 34+ info callbacks keyed by serviceName
    private val api34Executor by lazy { Executors.newSingleThreadExecutor() }
    private val api34Callbacks = LinkedHashMap<String, Any>()

    // API < 34 sequential resolve queue (legacy NsdManager rejects concurrent resolveService calls)
    private val legacyResolveQueue = ArrayDeque<NsdServiceInfo>()
    private var legacyResolving = false

    fun startDiscovery() {
        val manager = nsdManager
        if (manager == null) {
            _scanError.value = "Network service discovery is unavailable on this device"
            return
        }
        stopDiscovery()
        synchronized(lock) {
            peersByServiceName.clear()
            legacyResolveQueue.clear()
            legacyResolving = false
        }
        _peers.value = emptyList()
        _scanError.value = null
        _isScanning.value = true
        acquireMulticastLock()

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                _isScanning.value = true
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (discoveryListener !== this) return
                if (!serviceInfo.serviceType.contains("_servy._tcp")) return
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    registerInfoCallbackApi34(manager, serviceInfo)
                } else {
                    enqueueLegacyResolve(manager, serviceInfo)
                }
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    unregisterInfoCallbackApi34(manager, serviceInfo.serviceName)
                }
                synchronized(lock) {
                    peersByServiceName.remove(serviceInfo.serviceName)
                }
                publishPeers()
            }

            override fun onDiscoveryStopped(serviceType: String) {
                _isScanning.value = false
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                _isScanning.value = false
                _scanError.value = "Unable to scan Wi-Fi LAN (code $errorCode). You can still connect by IP/URL."
                stopDiscovery()
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                _isScanning.value = false
            }
        }

        discoveryListener = listener
        runCatching {
            manager.discoverServices(NsdPeerParser.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure { err ->
            discoveryListener = null
            _isScanning.value = false
            _scanError.value = err.message ?: "Unable to scan Wi-Fi LAN"
            releaseMulticastLock()
        }
    }

    fun stopDiscovery() {
        val manager = nsdManager
        val listener = synchronized(lock) {
            legacyResolveQueue.clear()
            legacyResolving = false
            val cur = discoveryListener
            discoveryListener = null
            cur
        }
        if (manager != null) {
            if (listener != null) {
                runCatching { manager.stopServiceDiscovery(listener) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val cbs = synchronized(lock) {
                    val list = api34Callbacks.values.toList()
                    api34Callbacks.clear()
                    list
                }
                for (cb in cbs) {
                    @Suppress("UNCHECKED_CAST")
                    runCatching {
                        manager.unregisterServiceInfoCallback(cb as NsdManager.ServiceInfoCallback)
                    }
                }
            }
        }
        _isScanning.value = false
        releaseMulticastLock()
    }

    fun reevaluateSelfFilter() {
        publishPeers()
    }

    private fun registerInfoCallbackApi34(manager: NsdManager, serviceInfo: NsdServiceInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        val name = serviceInfo.serviceName
        synchronized(lock) {
            if (api34Callbacks.containsKey(name) || discoveryListener == null) return
        }
        val callback = object : NsdManager.ServiceInfoCallback {
            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                synchronized(lock) { api34Callbacks.remove(name) }
            }

            override fun onServiceUpdated(updated: NsdServiceInfo) {
                val bestHost = pickBestHostAddress(updated.hostAddresses) ?: return
                val decoded = NsdPeerParser.decodeTxtAttributes(
                    rawAttributes = updated.attributes,
                    serviceName = updated.serviceName,
                    host = bestHost,
                    port = updated.port,
                ) ?: return
                synchronized(lock) {
                    peersByServiceName[updated.serviceName] = decoded
                }
                publishPeers()
            }

            override fun onServiceLost() {
                synchronized(lock) {
                    peersByServiceName.remove(name)
                }
                publishPeers()
            }

            override fun onServiceInfoCallbackUnregistered() {
                synchronized(lock) { api34Callbacks.remove(name) }
            }
        }
        synchronized(lock) {
            if (discoveryListener == null) return
            api34Callbacks[name] = callback
        }
        runCatching {
            manager.registerServiceInfoCallback(serviceInfo, api34Executor, callback)
        }.onFailure {
            synchronized(lock) { api34Callbacks.remove(name) }
        }
    }

    private fun unregisterInfoCallbackApi34(manager: NsdManager, serviceName: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        val cb = synchronized(lock) { api34Callbacks.remove(serviceName) } ?: return
        runCatching {
            manager.unregisterServiceInfoCallback(cb as NsdManager.ServiceInfoCallback)
        }
    }

    private fun enqueueLegacyResolve(manager: NsdManager, serviceInfo: NsdServiceInfo) {
        val nextToResolve: NsdServiceInfo?
        synchronized(lock) {
            if (discoveryListener == null) return
            legacyResolveQueue.addLast(serviceInfo)
            if (legacyResolving) return
            legacyResolving = true
            nextToResolve = legacyResolveQueue.pollFirst()
        }
        if (nextToResolve != null) {
            resolveNextLegacy(manager, nextToResolve)
        }
    }

    private fun resolveNextLegacy(manager: NsdManager, serviceInfo: NsdServiceInfo) {
        @Suppress("DEPRECATION")
        runCatching {
            manager.resolveService(
                serviceInfo,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(failedInfo: NsdServiceInfo, errorCode: Int) {
                        drainNextLegacyResolve(manager)
                    }

                    override fun onServiceResolved(resolved: NsdServiceInfo) {
                        @Suppress("DEPRECATION")
                        val hostAddr = resolved.host
                        val host = hostAddr?.let { pickBestHostAddress(listOf(it)) }
                        if (host != null) {
                            val decoded = NsdPeerParser.decodeTxtAttributes(
                                rawAttributes = resolved.attributes,
                                serviceName = resolved.serviceName,
                                host = host,
                                port = resolved.port,
                            )
                            if (decoded != null) {
                                synchronized(lock) {
                                    peersByServiceName[resolved.serviceName] = decoded
                                }
                                publishPeers()
                            }
                        }
                        drainNextLegacyResolve(manager)
                    }
                },
            )
        }.onFailure {
            drainNextLegacyResolve(manager)
        }
    }

    private fun drainNextLegacyResolve(manager: NsdManager) {
        val next = synchronized(lock) {
            if (discoveryListener == null) {
                legacyResolving = false
                legacyResolveQueue.clear()
                null
            } else {
                val polled = legacyResolveQueue.pollFirst()
                if (polled == null) legacyResolving = false
                polled
            }
        }
        if (next != null) {
            resolveNextLegacy(manager, next)
        }
    }

    private fun pickBestHostAddress(addresses: List<InetAddress>): String? {
        val ipv4 = addresses.firstOrNull { it is Inet4Address && !it.isLinkLocalAddress }
            ?: addresses.firstOrNull { it is Inet4Address }
        if (ipv4 != null) return ipv4.hostAddress
        val ipv6 = addresses.firstOrNull { !it.isLinkLocalAddress } ?: addresses.firstOrNull()
        return ipv6?.hostAddress?.substringBefore('%')
    }

    private fun publishPeers() {
        val selfInfo = selfFilterProvider()
        val deduped = LinkedHashMap<String, DiscoveredServyPeer>()
        val snapshot = synchronized(lock) { peersByServiceName.values.toList() }
        for (peer in snapshot) {
            if (NsdPeerParser.isSelfServer(
                    peer = peer,
                    localInstanceId = selfInfo.localInstanceId,
                    localRunningPort = selfInfo.localRunningPort,
                    localIps = selfInfo.localIps,
                )
            ) {
                continue
            }
            deduped[peer.stableKey] = peer
        }
        _peers.update { deduped.values.sortedBy { it.displayName.lowercase(Locale.US) } }
    }

    private fun acquireMulticastLock() {
        runCatching {
            val wm = wifiManager ?: return
            val existing = multicastLock ?: wm.createMulticastLock("Servy::MdnsDiscovery").apply {
                setReferenceCounted(false)
            }.also { multicastLock = it }
            if (!existing.isHeld) {
                existing.acquire()
            }
        }
    }

    private fun releaseMulticastLock() {
        runCatching {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        }
    }
}
