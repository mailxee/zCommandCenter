package com.example.xcommandcenter.desktop

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.xcommandcenter.XCommandCenterApp
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetAddress

/**
 * Not a check by itself: with DESKTOP_SERVE set to a port, serves desktop access on it for a few
 * minutes over the sample data, and writes the pairing code to DESKTOP_CODE_FILE, so a browser
 * script can drive the pages (§2.103). Skipped otherwise.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DesktopServeForBrowserTest {
    @Test
    fun serve() {
        val port = System.getenv("DESKTOP_SERVE")?.toIntOrNull()
        assumeTrue(port != null)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val c = (context as XCommandCenterApp).container
        var version = 1L
        val api = DesktopApi(c, c.desktopAccess, { version }, asset = { name -> runCatching { context.assets.open("desktop/$name").use { it.readBytes() } }.getOrNull() })
        val ssl = SelfSignedCert.sslContext(SelfSignedCert.create(listOf(InetAddress.getByName("127.0.0.1"))))
        val server = HttpServer(port!!, ssl, { r -> api.handle(r).also { if (r.method != "GET") version++ } }).apply { start() }
        val codeFile = File(System.getenv("DESKTOP_CODE_FILE") ?: "/tmp/desktop-code")
        val stop = File(codeFile.path + ".stop")
        val until = System.currentTimeMillis() + (System.getenv("DESKTOP_SECONDS")?.toLongOrNull() ?: 240) * 1000
        while (System.currentTimeMillis() < until && !stop.exists()) {
            codeFile.writeText(c.desktopAccess.code.value)
            Thread.sleep(200)
        }
        server.stop()
    }
}
