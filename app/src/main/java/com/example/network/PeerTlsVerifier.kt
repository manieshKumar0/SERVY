package com.example.network

import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Locale
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

data class PeerCertificateProbe(
    val sha256Hex: String,
    val formattedFingerprint: String,
    val subject: String,
    val sanIps: List<String>,
    val matchesAdvertisedFingerprint: Boolean?,
)

/**
 * Provides Trust-On-First-Use (TOFU) certificate inspection and strict SHA-256 certificate pinning
 * for connecting to nearby Servy servers over HTTPS without ever falling back to trust-all HTTP clients.
 */
object PeerTlsVerifier {

    fun certSha256Hex(cert: X509Certificate): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * Performs a short-lived TLS handshake solely to extract the peer's X.509 leaf certificate
     * for user confirmation or mDNS-advertised fingerprint comparison, closing immediately without
     * transmitting any HTTP requests or credentials.
     */
    fun probePeerCertificate(
        host: String,
        port: Int,
        advertisedFingerprintHex: String? = null,
        timeoutMs: Int = 6_000,
    ): Result<PeerCertificateProbe> = runCatching {
        require(host.isNotBlank()) { "Host cannot be empty" }
        require(port in 1..65535) { "Invalid port: $port" }

        var capturedLeaf: X509Certificate? = null
        val inspectorTm = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                val leaf = chain?.firstOrNull()
                    ?: throw CertificateException("Server presented no certificate")
                leaf.checkValidity()
                capturedLeaf = leaf
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(inspectorTm), SecureRandom())
        }

        Socket().use { rawSocket ->
            rawSocket.soTimeout = timeoutMs
            rawSocket.connect(InetSocketAddress(host, port), timeoutMs)
            (sslContext.socketFactory.createSocket(rawSocket, host, port, true) as SSLSocket).use { sslSocket ->
                sslSocket.soTimeout = timeoutMs
                sslSocket.startHandshake()
                val sessionLeaf = capturedLeaf
                    ?: (sslSocket.session.peerCertificates.firstOrNull() as? X509Certificate)
                    ?: throw CertificateException("Unable to inspect peer TLS certificate")
                sessionLeaf.checkValidity()

                val hex = certSha256Hex(sessionLeaf)
                val normalizedAdv = NsdPeerParser.normalizeFingerprintHex(advertisedFingerprintHex)
                val matchesAdv = normalizedAdv?.let { it == hex }
                val sanIps = extractSanIps(sessionLeaf)

                PeerCertificateProbe(
                    sha256Hex = hex,
                    formattedFingerprint = NsdPeerParser.formatFingerprintColon(hex),
                    subject = sessionLeaf.subjectX500Principal?.name ?: "Servy Server",
                    sanIps = sanIps,
                    matchesAdvertisedFingerprint = matchesAdv,
                )
            }
        }
    }

    /**
     * Builds an [OkHttpClient] that pins HTTPS strictly to [expectedFingerprintHex] and injects
     * the in-memory `servy_auth` session cookie only for the exact target `(expectedHost, expectedPort)`.
     */
    fun buildPeerHttpClient(
        expectedHost: String,
        expectedPort: Int,
        encrypted: Boolean,
        expectedFingerprintHex: String?,
        cookieProvider: () -> String?,
    ): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(45, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url
                val targetMatches = url.host.equals(expectedHost, ignoreCase = true) && url.port == expectedPort
                if (!targetMatches) {
                    throw SecurityException("Blocked unexpected redirect or cross-host request to ${url.host}:${url.port}")
                }
                val newBuilder = req.newBuilder()
                    .header("User-Agent", "Servy-Android-Client/${com.example.BuildConfig.VERSION_NAME}")
                val cookie = cookieProvider()
                if (!cookie.isNullOrBlank()) {
                    newBuilder.header("Cookie", "servy_auth=$cookie")
                }
                val method = req.method.uppercase(Locale.US)
                if (method == "POST" || method == "DELETE" || method == "PUT" || method == "PATCH") {
                    val hostForOrigin = if (expectedHost.contains(':') && !expectedHost.startsWith("[")) "[$expectedHost]" else expectedHost
                    val originScheme = if (encrypted) "https" else "http"
                    newBuilder.header("Origin", "$originScheme://$hostForOrigin:$expectedPort")
                }
                chain.proceed(newBuilder.build())
            }

        if (encrypted) {
            val normalizedPin = NsdPeerParser.normalizeFingerprintHex(expectedFingerprintHex)
                ?: throw IllegalArgumentException("Missing pinned TLS SHA-256 fingerprint for HTTPS peer")

            val pinnedTm = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                    val leaf = chain?.firstOrNull()
                        ?: throw CertificateException("Server presented no certificate")
                    leaf.checkValidity()
                    val actualHex = certSha256Hex(leaf)
                    if (actualHex != normalizedPin) {
                        throw CertificateException(
                            "TLS certificate fingerprint mismatch (expected ${normalizedPin.take(12)}, got ${actualHex.take(12)})"
                        )
                    }
                }

                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }

            val sslContext = SSLContext.getInstance("TLS").apply {
                init(null, arrayOf<TrustManager>(pinnedTm), SecureRandom())
            }

            val hostnameVerifier = HostnameVerifier { hostname, session ->
                if (!hostname.equals(expectedHost, ignoreCase = true)) return@HostnameVerifier false
                val leaf = runCatching { session.peerCertificates.firstOrNull() as? X509Certificate }.getOrNull()
                    ?: return@HostnameVerifier false
                certSha256Hex(leaf) == normalizedPin
            }

            builder.sslSocketFactory(sslContext.socketFactory, pinnedTm)
            builder.hostnameVerifier(hostnameVerifier)
        }

        return builder.build()
    }

    private fun extractSanIps(cert: X509Certificate): List<String> {
        val altNames = runCatching { cert.subjectAlternativeNames }.getOrNull() ?: return emptyList()
        val ips = mutableListOf<String>()
        for (entry in altNames) {
            if (entry.size >= 2 && (entry[0] as? Int) == 7) {
                val ip = entry[1] as? String
                if (!ip.isNullOrBlank()) ips.add(ip)
            }
        }
        return ips
    }
}
