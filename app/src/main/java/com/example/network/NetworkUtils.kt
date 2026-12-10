package com.example.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.nio.channels.ServerSocketChannel
import java.security.SecureRandom

enum class InterfaceKind(val label: String) {
    HOTSPOT("Hotspot"),
    USB("USB Tether"),
    WIFI("Wi-Fi"),
    ETHERNET("Ethernet"),
    OTHER("Local"),
}

data class NetworkAddressInfo(
    val ip: String,
    val interfaceName: String,
    val kind: InterfaceKind,
)

object NetworkUtils {

    private val portRng = SecureRandom()

    fun findAvailableRandomPort(excludePort: Int = -1): Int {
        repeat(48) {
            val candidate = 10240 + portRng.nextInt(54760) // 10240..64999
            if (candidate == excludePort) return@repeat
            val available = runCatching {
                ServerSocketChannel.open().use { ch ->
                    ch.socket().reuseAddress = true
                    ch.bind(InetSocketAddress("0.0.0.0", candidate))
                    true
                }
            }.getOrDefault(false)
            if (available) return candidate
        }
        return runCatching {
            ServerSocketChannel.open().use { ch ->
                ch.bind(InetSocketAddress("0.0.0.0", 0))
                val p = ch.socket().localPort
                if (p > 0 && p != excludePort) p else 18443
            }
        }.getOrDefault(if (excludePort == 18443) 28443 else 18443)
    }

    fun getLocalAddresses(): List<NetworkAddressInfo> = getLocalAddresses(context = null)

    fun getLocalAddresses(context: Context?): List<NetworkAddressInfo> {
        val byIp = LinkedHashMap<String, NetworkAddressInfo>()

        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces != null && interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.name.orEmpty().lowercase()
                if (isExcludedInterface(name)) continue
                val addresses = iface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val addr = addresses.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        val ip = addr.hostAddress ?: continue
                        val kind = classifyInterface(name, ip)
                        byIp.putIfAbsent(
                            ip,
                            NetworkAddressInfo(
                                ip = ip,
                                interfaceName = iface.name ?: "net",
                                kind = kind,
                            ),
                        )
                    }
                }
            }
        } catch (_: Exception) {
            // Best-effort network scan
        }

        if (context != null) {
            runCatching {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                if (cm != null) {
                    @Suppress("DEPRECATION")
                    val nets = cm.allNetworks
                    for (net in nets) {
                        val caps = cm.getNetworkCapabilities(net) ?: continue
                        val isLocalTransport = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                                caps.hasTransport(NetworkCapabilities.TRANSPORT_USB))
                        if (!isLocalTransport) continue
                        val lp = cm.getLinkProperties(net) ?: continue
                        val ifaceName = lp.interfaceName.orEmpty().ifBlank {
                            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) "eth0" else "wlan0"
                        }
                        if (isExcludedInterface(ifaceName.lowercase())) continue
                        for (la in lp.linkAddresses) {
                            val addr = la.address
                            if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                                val ip = addr.hostAddress ?: continue
                                val kind = classifyInterface(ifaceName.lowercase(), ip)
                                byIp.putIfAbsent(
                                    ip,
                                    NetworkAddressInfo(
                                        ip = ip,
                                        interfaceName = ifaceName,
                                        kind = kind,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }

        return byIp.values.sortedWith(
            compareBy<NetworkAddressInfo> { it.kind.ordinal }
                .thenByDescending { it.ip.endsWith(".1") }
                .thenByDescending { it.ip.startsWith("192.168.") }
                .thenBy { it.interfaceName }
        )
    }

    private fun isExcludedInterface(lowerName: String): Boolean =
        lowerName.startsWith("rmnet") ||
            lowerName.startsWith("v4-") ||
            lowerName.startsWith("clat") ||
            lowerName.startsWith("r_rmnet") ||
            lowerName.startsWith("epdg") ||
            lowerName.startsWith("ccmni") ||
            lowerName.startsWith("pdp") ||
            lowerName.startsWith("dummy") ||
            lowerName.startsWith("tun") ||
            lowerName.startsWith("ppp") ||
            lowerName.startsWith("p2p") ||
            lowerName.startsWith("bt-pan") ||
            lowerName.startsWith("sit") ||
            lowerName.startsWith("ip6tnl") ||
            lowerName.startsWith("gre") ||
            lowerName.startsWith("wwan") ||
            lowerName.startsWith("seth_") ||
            lowerName.startsWith("ip_vti") ||
            lowerName.startsWith("xfrm") ||
            lowerName.startsWith("ipsec") ||
            lowerName == "lo"

    private fun classifyInterface(name: String, ip: String): InterfaceKind {
        return when {
            name.startsWith("rndis") ||
                name.startsWith("usb") ||
                name.startsWith("ncm") ||
                name.startsWith("ecm") ||
                name.contains("tether") -> InterfaceKind.USB

            name.startsWith("ap") ||
                name.startsWith("swlan") ||
                name.startsWith("softap") ||
                name.startsWith("wlan1") ||
                name.startsWith("wlan2") ||
                ip.startsWith("192.168.43.") ||
                ip.startsWith("192.168.137.") -> InterfaceKind.HOTSPOT

            name.startsWith("wlan") || name.startsWith("wifi") -> {
                // On some OEMs, hotspot runs directly on wlan0 with a .1 gateway IP
                if (ip.endsWith(".1") && (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172."))) {
                    InterfaceKind.HOTSPOT
                } else {
                    InterfaceKind.WIFI
                }
            }

            name.startsWith("eth") -> InterfaceKind.ETHERNET
            else -> InterfaceKind.OTHER
        }
    }
}
