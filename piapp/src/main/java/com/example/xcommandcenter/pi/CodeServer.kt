package com.example.xcommandcenter.pi

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket

/**
 * A tiny web server on the phone that hands Manage Everything to a Pi on the same Wi-Fi, as zWeather
 * and zCamera do:
 *   GET /get                        -> install script, pointing back at this phone, with the upload code
 *   GET /manage-everything-pi.tgz   -> the Pi service and the web app, bundled into this app at build time
 * Runs only while sharing is switched on.
 */
class CodeServer(private val context: Context, private val code: String, val port: Int = 8767) {
    private var socket: ServerSocket? = null
    private var job: Job? = null

    fun start(scope: CoroutineScope, onRequest: (String) -> Unit) {
        if (job != null) return
        val s = ServerSocket(port)
        socket = s
        job = scope.launch(Dispatchers.IO) {
            while (isActive) {
                val client = try { s.accept() } catch (_: Exception) { break }
                launch { runCatching { handle(client, onRequest) }.onFailure { onRequest("✖ Couldn't send to the Pi: ${it.message ?: it.javaClass.simpleName}") } }
            }
        }
    }

    fun stop() {
        runCatching { socket?.close() }
        job?.cancel(); socket = null; job = null
    }

    private fun handle(client: Socket, onRequest: (String) -> Unit): Unit = client.use { c ->
        c.soTimeout = 15_000
        val reader = BufferedReader(InputStreamReader(c.getInputStream()))
        val line = reader.readLine() ?: return
        while (true) { val h = reader.readLine() ?: break; if (h.isEmpty()) break }
        val path = line.split(" ").getOrNull(1) ?: "/"
        val out = c.getOutputStream()
        fun head(code: String, type: String, len: Long) = out.write(
            "HTTP/1.1 $code\r\nContent-Type: $type\r\nContent-Length: $len\r\nConnection: close\r\n\r\n".toByteArray(),
        )
        when (path) {
            "/get" -> {
                val script = bootstrap(context.assets.open("bootstrap.sh").bufferedReader().readText(), "http://${c.localAddress.hostAddress}:$port", code)
                    .toByteArray()
                head("200 OK", "text/x-shellscript", script.size.toLong()); out.write(script)
                onRequest("Pi asked for the install script")
            }
            "/$BUNDLE" -> {
                // Via a file: a compressed asset can't tell its length, and the Pi's curl needs it.
                val file = java.io.File(context.cacheDir, BUNDLE)
                context.assets.open(BUNDLE).use { i -> file.outputStream().use { o -> i.copyTo(o) } }
                head("200 OK", "application/gzip", file.length())
                file.inputStream().use { it.copyTo(out) }
                onRequest("✔ Pi downloaded Manage Everything. It's installing; watch the Pi's terminal.")
            }
            else -> { val b = "Not found\n".toByteArray(); head("404 Not Found", "text/plain", b.size.toLong()); out.write(b) }
        }
        out.flush()
    }

    companion object {
        private const val BUNDLE = "manage-everything-pi.tgz"

        /** The install script with this phone's address and the upload code filled in (only safe characters). */
        fun bootstrap(template: String, source: String, code: String): String =
            template.replace("__SOURCE__", source.filter { it.isLetterOrDigit() || it in ".:/" })
                .replace("__CODE__", code.filter { it.isLetterOrDigit() || it == '-' })

        /** The phone's IPv4 address on Wi-Fi (not the Tailscale or mobile-data one). */
        fun wifiAddress(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback && (it.name.startsWith("wlan") || it.name.startsWith("swlan")) }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
        }.getOrNull()
    }
}
