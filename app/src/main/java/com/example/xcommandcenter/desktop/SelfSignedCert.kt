package com.example.xcommandcenter.desktop

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.net.InetAddress
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

/**
 * The phone's own certificate for desktop access (§2.103): an RSA key and a self-signed X.509
 * certificate, made once and kept in the app's private files. Android has no public API that
 * makes certificates, and a library for it would add megabytes, so the certificate's few fields
 * are written here in DER by hand. Browsers warn about it (no authority they trust signed it);
 * the connection is still encrypted, and the pairing code decides who gets in.
 */
object SelfSignedCert {
    private const val ALIAS = "desktop"
    // The file is in the app's private storage, where nothing else can read it; the password is only what PKCS12 needs.
    private val PASSWORD = "manage-everything".toCharArray()

    /** The key and certificate in [file], made (with [ips] and localhost as its names) the first time. */
    fun load(file: File, ips: List<InetAddress> = emptyList()): KeyStore {
        if (file.exists()) {
            runCatching { return KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, PASSWORD) } } }
        }
        val store = create(ips)
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.outputStream().use { store.store(it, PASSWORD) }
        tmp.renameTo(file)
        return store
    }

    fun create(ips: List<InetAddress>, now: ZonedDateTime = ZonedDateTime.now(ZoneOffset.UTC)): KeyStore {
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048, SecureRandom()) }.generateKeyPair()
        val cert = certificate(keys, ips, now)
        return KeyStore.getInstance("PKCS12").apply {
            load(null, null)
            setKeyEntry(ALIAS, keys.private, PASSWORD, arrayOf(cert))
        }
    }

    fun sslContext(store: KeyStore): SSLContext {
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, PASSWORD) }
        return SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, SecureRandom()) }
    }

    fun certificateOf(store: KeyStore): X509Certificate = store.getCertificate(ALIAS) as X509Certificate

    /** "AB:12:…": the certificate's SHA-256 fingerprint, which the browser's certificate viewer shows, to check it is the phone's. */
    fun fingerprint(cert: X509Certificate): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString(":") { "%02X".format(it) }

    fun certificate(keys: KeyPair, ips: List<InetAddress>, now: ZonedDateTime): X509Certificate {
        val sha256Rsa = seq(oid("1.2.840.113549.1.1.11"), byteArrayOf(0x05, 0x00))
        val name = seq(set(seq(oid("2.5.4.3"), tlv(0x0C, "Manage Everything".toByteArray()))))
        val names = buildList {
            add(tlv(0x82, "localhost".toByteArray()))
            ips.forEach { add(tlv(0x87, it.address)) }
        }
        val extensions = seq(
            extension("2.5.29.19", seq(), critical = true),
            // digitalSignature and keyEncipherment.
            extension("2.5.29.15", byteArrayOf(0x03, 0x02, 0x05, 0xA0.toByte()), critical = true),
            extension("2.5.29.37", seq(oid("1.3.6.1.5.5.7.3.1"))),
            extension("2.5.29.17", seq(*names.toTypedArray())),
        )
        val serial = BigInteger(64, SecureRandom()).abs().add(BigInteger.ONE)
        val tbs = seq(
            tlv(0xA0, integer(BigInteger.valueOf(2))),
            integer(serial),
            sha256Rsa,
            name,
            seq(time(now.minusDays(1)), time(now.plusDays(3650))),
            name,
            keys.public.encoded,
            tlv(0xA3, extensions),
        )
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(keys.private)
            update(tbs)
            sign()
        }
        val der = seq(tbs, sha256Rsa, tlv(0x03, byteArrayOf(0) + signature))
        return CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der)) as X509Certificate
    }

    private fun extension(id: String, value: ByteArray, critical: Boolean = false): ByteArray =
        if (critical) seq(oid(id), byteArrayOf(0x01, 0x01, 0xFF.toByte()), tlv(0x04, value)) else seq(oid(id), tlv(0x04, value))

    // UTCTime up to 2049, GeneralizedTime after, as X.509 asks.
    private fun time(t: ZonedDateTime): ByteArray =
        if (t.year < 2050) tlv(0x17, t.format(DateTimeFormatter.ofPattern("yyMMddHHmmss'Z'")).toByteArray())
        else tlv(0x18, t.format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss'Z'")).toByteArray())

    private fun integer(v: BigInteger) = tlv(0x02, v.toByteArray())
    private fun seq(vararg parts: ByteArray) = tlv(0x30, parts.fold(ByteArray(0)) { a, b -> a + b })
    private fun set(vararg parts: ByteArray) = tlv(0x31, parts.fold(ByteArray(0)) { a, b -> a + b })

    private fun oid(dotted: String): ByteArray {
        val parts = dotted.split('.').map { it.toLong() }
        val out = ByteArrayOutputStream()
        out.write((parts[0] * 40 + parts[1]).toInt())
        for (p in parts.drop(2)) {
            val groups = mutableListOf<Int>()
            var v = p
            do { groups.add((v and 0x7F).toInt()); v = v shr 7 } while (v > 0)
            groups.reversed().forEachIndexed { i, g -> out.write(if (i < groups.size - 1) g or 0x80 else g) }
        }
        return tlv(0x06, out.toByteArray())
    }

    private fun tlv(tag: Int, value: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val n = value.size
        when {
            n < 0x80 -> out.write(n)
            n < 0x100 -> { out.write(0x81); out.write(n) }
            n < 0x10000 -> { out.write(0x82); out.write(n shr 8); out.write(n and 0xFF) }
            else -> { out.write(0x83); out.write(n shr 16); out.write((n shr 8) and 0xFF); out.write(n and 0xFF) }
        }
        out.write(value)
        return out.toByteArray()
    }
}
