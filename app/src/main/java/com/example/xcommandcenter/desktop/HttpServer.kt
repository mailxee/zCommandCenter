package com.example.xcommandcenter.desktop

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLDecoder
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

/** One HTTP request, as [HttpServer] read it. Header names are lower case. */
class Request(
    val method: String,
    val path: String,
    val query: Map<String, String>,
    val headers: Map<String, String>,
    val body: ByteArray,
    val remote: InetAddress?,
) {
    val cookies: Map<String, String> by lazy {
        headers["cookie"].orEmpty().split(';').mapNotNull { part ->
            val i = part.indexOf('=')
            if (i <= 0) null else part.substring(0, i).trim() to part.substring(i + 1).trim()
        }.toMap()
    }

    val text: String get() = body.decodeToString()
}

class Response(val status: Int, val type: String, val body: ByteArray, val headers: Map<String, String> = emptyMap()) {
    companion object {
        fun text(status: Int, text: String) = Response(status, "text/plain; charset=utf-8", text.toByteArray())
        fun json(text: String, status: Int = 200, headers: Map<String, String> = emptyMap()) =
            Response(status, "application/json; charset=utf-8", text.toByteArray(), headers)
    }
}

/**
 * A small HTTP/1.1 server for desktop access (§2.103), over TLS when [ssl] is given: enough for a
 * browser on the same Wi-Fi (requests with a Content-Length body, keep-alive), and nothing more.
 * Each connection is served on a pool thread; [handler] runs there and may block. Connections from
 * outside the local network are closed at once ([isLocal]).
 */
class HttpServer(
    private val port: Int,
    private val ssl: SSLContext?,
    private val handler: (Request) -> Response,
    private val allowed: (InetAddress) -> Boolean = ::isLocal,
) {
    private var server: ServerSocket? = null
    private var pool: ExecutorService? = null
    @Volatile private var running = false

    /** The port it listens on, once started (useful when started on port 0). */
    val localPort: Int get() = server?.localPort ?: port

    fun start() {
        val socket = (ssl?.serverSocketFactory?.createServerSocket() ?: ServerSocket()).apply {
            reuseAddress = true
            bind(java.net.InetSocketAddress(port), 50)
        }
        server = socket
        val threads = Executors.newFixedThreadPool(THREADS) { r -> Thread(r, "desktop-http").apply { isDaemon = true } }
        pool = threads
        running = true
        Thread({
            while (running) {
                val client = try { socket.accept() } catch (e: IOException) { if (running) continue else break }
                if (client.inetAddress?.let(allowed) != true) {
                    runCatching { client.close() }
                    continue
                }
                runCatching { threads.execute { serve(client) } }.onFailure { runCatching { client.close() } }
            }
        }, "desktop-accept").apply { isDaemon = true }.start()
    }

    fun stop() {
        running = false
        runCatching { server?.close() }
        pool?.shutdownNow()
        pool?.awaitTermination(2, TimeUnit.SECONDS)
        server = null
        pool = null
    }

    private fun serve(socket: Socket) {
        socket.use { s ->
            try {
                s.soTimeout = IDLE_MS
                (s as? SSLSocket)?.startHandshake()
                val input = BufferedInputStream(s.getInputStream())
                val output = s.getOutputStream()
                while (running) {
                    val request = read(input, s.inetAddress) ?: break
                    val response = try {
                        handler(request)
                    } catch (e: Exception) {
                        Response.text(500, "Something went wrong: ${e.message ?: e.javaClass.simpleName}")
                    }
                    val close = request.headers["connection"].equals("close", ignoreCase = true)
                    write(output, response, close)
                    if (close) break
                }
            } catch (_: SocketException) {
            } catch (_: IOException) {
                // A browser that drops the connection, refuses the certificate, or a bad request: nothing to answer.
            } catch (e: BadRequest) {
                runCatching { write(s.getOutputStream(), Response.text(e.status, e.message ?: "Bad request"), close = true) }
            }
        }
    }

    private class BadRequest(val status: Int, message: String) : Exception(message)

    /** The next request on the connection; null when the browser closed it. */
    private fun read(input: InputStream, remote: InetAddress?): Request? {
        val first = line(input) ?: return null
        if (first.isEmpty()) return read(input, remote)
        val parts = first.split(' ')
        if (parts.size < 3) throw BadRequest(400, "Bad request line")
        val headers = HashMap<String, String>()
        var size = first.length
        while (true) {
            val h = line(input) ?: throw BadRequest(400, "Headers cut off")
            if (h.isEmpty()) break
            size += h.length
            if (size > MAX_HEADERS) throw BadRequest(431, "Headers too large")
            val i = h.indexOf(':')
            if (i > 0) headers[h.substring(0, i).trim().lowercase()] = h.substring(i + 1).trim()
        }
        if (headers["transfer-encoding"] != null) throw BadRequest(411, "Send a Content-Length")
        val length = headers["content-length"]?.toLongOrNull() ?: 0L
        if (length > MAX_BODY) throw BadRequest(413, "Too large")
        val body = ByteArray(length.toInt())
        var read = 0
        while (read < body.size) {
            val n = input.read(body, read, body.size - read)
            if (n < 0) throw BadRequest(400, "Body cut off")
            read += n
        }
        val target = parts[1]
        val q = target.indexOf('?')
        val path = decode(if (q < 0) target else target.substring(0, q))
        val query = if (q < 0) emptyMap() else target.substring(q + 1).split('&').filter { it.isNotEmpty() }.associate { p ->
            val e = p.indexOf('=')
            if (e < 0) decode(p) to "" else decode(p.substring(0, e)) to decode(p.substring(e + 1))
        }
        return Request(parts[0].uppercase(), path, query, headers, body, remote)
    }

    private fun decode(s: String) = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

    private fun line(input: InputStream): String? {
        val out = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return if (out.size() == 0) null else out.toString("ISO-8859-1")
            if (b == '\n'.code) break
            if (b != '\r'.code) out.write(b)
            if (out.size() > MAX_HEADERS) throw BadRequest(431, "Line too long")
        }
        return out.toString("ISO-8859-1")
    }

    private fun write(out: OutputStream, r: Response, close: Boolean) {
        val head = StringBuilder()
        head.append("HTTP/1.1 ").append(r.status).append(' ').append(reason(r.status)).append("\r\n")
        head.append("Content-Type: ").append(r.type).append("\r\n")
        head.append("Content-Length: ").append(r.body.size).append("\r\n")
        head.append("Connection: ").append(if (close) "close" else "keep-alive").append("\r\n")
        head.append("X-Content-Type-Options: nosniff\r\n")
        head.append("Referrer-Policy: no-referrer\r\n")
        if (!r.headers.containsKey("Cache-Control")) head.append("Cache-Control: no-store\r\n")
        r.headers.forEach { (k, v) -> head.append(k).append(": ").append(v).append("\r\n") }
        head.append("\r\n")
        out.write(head.toString().toByteArray(Charsets.ISO_8859_1))
        out.write(r.body)
        out.flush()
    }

    private fun reason(code: Int) = when (code) {
        200 -> "OK"; 204 -> "No Content"; 302 -> "Found"; 400 -> "Bad Request"; 401 -> "Unauthorized"; 403 -> "Forbidden"
        404 -> "Not Found"; 405 -> "Method Not Allowed"; 409 -> "Conflict"; 411 -> "Length Required"; 413 -> "Payload Too Large"
        422 -> "Unprocessable Entity"; 429 -> "Too Many Requests"; 431 -> "Request Header Fields Too Large"; else -> if (code >= 500) "Error" else "OK"
    }

    companion object {
        private const val THREADS = 8
        private const val IDLE_MS = 60_000
        private const val MAX_HEADERS = 32 * 1024
        const val MAX_BODY = 16L shl 20

        /** The home network: private, link-local and loopback addresses only. */
        fun isLocal(a: InetAddress): Boolean = when {
            a.isLoopbackAddress || a.isLinkLocalAddress || a.isSiteLocalAddress -> true
            // IPv6 unique local addresses (fc00::/7).
            a is Inet6Address -> (a.address[0].toInt() and 0xFE) == 0xFC
            // 100.64.0.0/10 is a carrier's network, not a home one.
            a is Inet4Address -> false
            else -> false
        }
    }
}
