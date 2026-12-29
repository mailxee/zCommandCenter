package com.example.xcommandcenter.desktop

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.URL
import java.nio.file.Files
import java.security.KeyStore
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory

/** The phone's own certificate and the small HTTPS server of desktop access (§2.103). */
class HttpServerTest {
    private var server: HttpServer? = null

    @After
    fun stop() { server?.stop() }

    /** A client that trusts exactly [cert], as a browser does once the warning is passed. */
    private fun trusting(cert: X509Certificate): SSLContext {
        val ks = KeyStore.getInstance("PKCS12").apply { load(null, null); setCertificateEntry("phone", cert) }
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(ks) }
        return SSLContext.getInstance("TLS").apply { init(null, tmf.trustManagers, null) }
    }

    @Test
    fun theCertificateNamesThePhoneAndIsKeptBetweenStarts() {
        val dir = Files.createTempDirectory("cert").toFile()
        val file = File(dir, "c.p12")
        val ip = InetAddress.getByName("192.168.1.23")
        val first = SelfSignedCert.certificateOf(SelfSignedCert.load(file, listOf(ip)))
        first.checkValidity()
        first.verify(first.publicKey)
        assertEquals("CN=Manage Everything", first.subjectX500Principal.name)
        val names = first.subjectAlternativeNames.map { it[1].toString() }.toSet()
        assertTrue("localhost" in names)
        assertTrue("192.168.1.23" in names)
        assertEquals(listOf("1.3.6.1.5.5.7.3.1"), first.extendedKeyUsage)
        val again = SelfSignedCert.certificateOf(SelfSignedCert.load(file, emptyList()))
        assertEquals(SelfSignedCert.fingerprint(first), SelfSignedCert.fingerprint(again))
        dir.deleteRecursively()
    }

    @Test
    fun itAnswersOverTlsWithBodiesAndHeaders() {
        val store = SelfSignedCert.create(listOf(InetAddress.getByName("127.0.0.1")))
        val seen = mutableListOf<Request>()
        server = HttpServer(0, SelfSignedCert.sslContext(store), { r ->
            seen += r
            Response.json("""{"echo":"${r.text}","path":"${r.path}","q":"${r.query["q"]}"}""", headers = mapOf("Set-Cookie" to "a=b"))
        }).also { it.start() }
        val url = URL("https://localhost:${server!!.localPort}/api/x%20y?q=hello%20there")
        val conn = (url.openConnection() as HttpsURLConnection).apply {
            sslSocketFactory = trusting(SelfSignedCert.certificateOf(store)).socketFactory
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Cookie", "me_desktop=tok; other=1")
            outputStream.use { it.write("hé".toByteArray()) }
        }
        assertEquals(200, conn.responseCode)
        assertEquals("a=b", conn.getHeaderField("Set-Cookie"))
        assertEquals("nosniff", conn.getHeaderField("X-Content-Type-Options"))
        val body = conn.inputStream.use { it.readBytes().decodeToString() }
        assertEquals("""{"echo":"hé","path":"/api/x y","q":"hello there"}""", body)
        assertEquals("tok", seen.single().cookies["me_desktop"])
        assertEquals("POST", seen.single().method)
    }

    @Test
    fun onlyTheHomeNetworkIsLocal() {
        fun local(a: String) = HttpServer.isLocal(InetAddress.getByName(a))
        assertTrue(local("192.168.0.5"))
        assertTrue(local("10.1.2.3"))
        assertTrue(local("172.20.0.1"))
        assertTrue(local("127.0.0.1"))
        assertTrue(local("fe80::1"))
        assertTrue(local("fd12:3456::1"))
        assertFalse(local("8.8.8.8"))
        assertFalse(local("100.64.1.1"))
        assertFalse(local("2001:4860:4860::8888"))
    }

    @Test
    fun browserNamesAreShort() {
        assertEquals(
            "Chrome on Windows",
            DesktopApi.browserName("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"),
        )
        assertEquals("Edge on Windows", DesktopApi.browserName("Mozilla/5.0 (Windows NT 10.0) Chrome/131 Safari/537.36 Edg/131.0"))
        assertEquals("Safari on Mac", DesktopApi.browserName("Mozilla/5.0 (Macintosh; Intel Mac OS X 14_0) AppleWebKit/605 Version/17.0 Safari/605.1.15"))
    }
}
