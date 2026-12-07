package com.example.security

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.net.InetAddress
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

data class TlsIdentity(
    val sslContext: SSLContext,
    val sha256Fingerprint: String,
    val sanIps: List<String>,
)

/**
 * Generates an on-device ECDSA P-256 self-signed X.509 v3 certificate encoded in pure ASN.1 DER
 * so encrypted HTTPS transfers work out-of-the-box with zero external crypto dependencies.
 */
object SelfSignedCertGenerator {

    private var cachedKey: String? = null
    private var cachedIdentity: TlsIdentity? = null

    @Synchronized
    fun getOrCreateIdentity(sanIps: List<String>, forceRotate: Boolean = false): TlsIdentity {
        val normalizedIps = (sanIps + listOf("192.168.43.1", "127.0.0.1")).distinct().sorted()
        val cacheKey = normalizedIps.joinToString(",")
        val existing = cachedIdentity
        if (!forceRotate && existing != null && cachedKey == cacheKey) {
            return existing
        }
        val created = generate(normalizedIps)
        cachedKey = cacheKey
        cachedIdentity = created
        return created
    }

    fun generate(sanIps: List<String>): TlsIdentity {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
        val keyPair = kpg.generateKeyPair()

        val certDer = buildSelfSignedX509Der(keyPair, sanIps)
        val certFactory = CertificateFactory.getInstance("X.509")
        val cert = certFactory.generateCertificate(ByteArrayInputStream(certDer)) as X509Certificate

        val password = CharArray(0)
        val keyStore = KeyStore.getInstance("PKCS12").apply {
            load(null, null)
            setKeyEntry("steeldrop", keyPair.private, password, arrayOf(cert))
        }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore, password)
        }
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(kmf.keyManagers, null, SecureRandom())
            runCatching {
                serverSessionContext.sessionCacheSize = 64
                serverSessionContext.sessionTimeout = 3600
            }
        }

        val digest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
        val fingerprint = digest.joinToString(":") { "%02X".format(it) }

        return TlsIdentity(
            sslContext = sslContext,
            sha256Fingerprint = fingerprint,
            sanIps = sanIps,
        )
    }

    private fun buildSelfSignedX509Der(keyPair: KeyPair, sanIps: List<String>): ByteArray {
        val now = System.currentTimeMillis()
        val notBefore = Date(now - 24L * 60 * 60 * 1000)
        // 365 days complies with modern macOS/Chrome/Safari leaf cert max validity (397 days)
        val notAfter = Date(now + 365L * 24 * 60 * 60 * 1000)

        val serialBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val serial = BigInteger(1, serialBytes)

        // OIDs
        val oidEcdsaWithSha256 = oid(1, 2, 840, 10045, 4, 3, 2)
        val oidCommonName = oid(2, 5, 4, 3)
        val oidOrg = oid(2, 5, 4, 10)
        val oidBasicConstraints = oid(2, 5, 29, 19)
        val oidKeyUsage = oid(2, 5, 29, 15)
        val oidExtKeyUsage = oid(2, 5, 29, 37)
        val oidServerAuth = oid(1, 3, 6, 1, 5, 5, 7, 3, 1)
        val oidSubjectAltName = oid(2, 5, 29, 17)

        val sigAlgId = derSequence(oidEcdsaWithSha256)
        val name = derSequence(
            derSet(derSequence(oidOrg, derUtf8("SteelDrop"))),
            derSet(derSequence(oidCommonName, derUtf8("SteelDrop Local Server"))),
        )
        val validity = derSequence(derUtcTime(notBefore), derUtcTime(notAfter))

        // Extensions
        val basicConstraintsExt = derSequence(
            oidBasicConstraints,
            derBoolean(true),
            derOctetString(derSequence()), // CA:FALSE
        )
        // KeyUsage: digitalSignature (bit 0) + keyEncipherment (bit 2) -> 0xA0, unused bits = 5
        val keyUsageExt = derSequence(
            oidKeyUsage,
            derBoolean(true),
            derOctetString(derBitString(byteArrayOf(0xA0.toByte()), unusedBits = 5)),
        )
        val extKeyUsageExt = derSequence(
            oidExtKeyUsage,
            derOctetString(derSequence(oidServerAuth)),
        )

        val sanEntries = mutableListOf<ByteArray>()
        sanEntries.add(derTaggedPrimitive(0x82, "steeldrop.local".toByteArray(Charsets.US_ASCII)))
        sanIps.distinct().forEach { ip ->
            runCatching {
                val addrBytes = InetAddress.getByName(ip).address
                if (addrBytes.size == 4 || addrBytes.size == 16) {
                    sanEntries.add(derTaggedPrimitive(0x87, addrBytes))
                }
            }
        }
        val sanExt = derSequence(
            oidSubjectAltName,
            derOctetString(derSequence(*sanEntries.toTypedArray())),
        )

        val extensionsBlock = derTaggedConstructed(
            0xA3,
            derSequence(basicConstraintsExt, keyUsageExt, extKeyUsageExt, sanExt),
        )

        val tbsCertificate = derSequence(
            derTaggedConstructed(0xA0, derInteger(BigInteger.valueOf(2))), // v3
            derInteger(serial),
            sigAlgId,
            name, // issuer
            validity,
            name, // subject
            keyPair.public.encoded, // SubjectPublicKeyInfo DER
            extensionsBlock,
        )

        val sig = Signature.getInstance("SHA256withECDSA").apply {
            initSign(keyPair.private)
            update(tbsCertificate)
        }.sign()

        return derSequence(
            tbsCertificate,
            sigAlgId,
            derBitString(sig, unusedBits = 0),
        )
    }

    private fun derSequence(vararg items: ByteArray): ByteArray = derTag(0x30, concat(*items))
    private fun derSet(vararg items: ByteArray): ByteArray = derTag(0x31, concat(*items))
    private fun derTaggedConstructed(tag: Int, content: ByteArray): ByteArray = derTag(tag, content)
    private fun derTaggedPrimitive(tag: Int, content: ByteArray): ByteArray = derTag(tag, content)
    private fun derOctetString(content: ByteArray): ByteArray = derTag(0x04, content)
    private fun derBoolean(value: Boolean): ByteArray = derTag(0x01, byteArrayOf(if (value) 0xFF.toByte() else 0x00))
    private fun derUtf8(text: String): ByteArray = derTag(0x0C, text.toByteArray(Charsets.UTF_8))

    private fun derInteger(value: BigInteger): ByteArray = derTag(0x02, value.toByteArray())

    private fun derBitString(bytes: ByteArray, unusedBits: Int): ByteArray {
        val out = ByteArray(bytes.size + 1)
        out[0] = unusedBits.toByte()
        System.arraycopy(bytes, 0, out, 1, bytes.size)
        return derTag(0x03, out)
    }

    private fun derUtcTime(date: Date): ByteArray {
        val fmt = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return derTag(0x17, fmt.format(date).toByteArray(Charsets.US_ASCII))
    }

    private fun oid(vararg arcs: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(arcs[0] * 40 + arcs[1])
        for (i in 2 until arcs.size) {
            encodeOidArc(out, arcs[i])
        }
        return derTag(0x06, out.toByteArray())
    }

    private fun encodeOidArc(out: ByteArrayOutputStream, value: Int) {
        if (value < 128) {
            out.write(value)
            return
        }
        val bytes = mutableListOf<Int>()
        var v = value
        bytes.add(v and 0x7F)
        v = v ushr 7
        while (v > 0) {
            bytes.add((v and 0x7F) or 0x80)
            v = v ushr 7
        }
        for (i in bytes.size - 1 downTo 0) {
            out.write(bytes[i])
        }
    }

    private fun derTag(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val len = content.size
        when {
            len < 128 -> out.write(len)
            len <= 0xFF -> {
                out.write(0x81)
                out.write(len)
            }
            len <= 0xFFFF -> {
                out.write(0x82)
                out.write(len ushr 8)
                out.write(len and 0xFF)
            }
            else -> {
                out.write(0x83)
                out.write((len ushr 16) and 0xFF)
                out.write((len ushr 8) and 0xFF)
                out.write(len and 0xFF)
            }
        }
        out.write(content)
        return out.toByteArray()
    }

    private fun concat(vararg arrays: ByteArray): ByteArray {
        val total = arrays.sumOf { it.size }
        val result = ByteArray(total)
        var offset = 0
        for (a in arrays) {
            System.arraycopy(a, 0, result, offset, a.size)
            offset += a.size
        }
        return result
    }
}
