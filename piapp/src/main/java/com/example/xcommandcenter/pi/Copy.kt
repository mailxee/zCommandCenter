package com.example.xcommandcenter.pi

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Reads Manage Everything's copy (§2.94) and sends it to the Pi. */
object Copy {
    /** The Manage Everything apps whose copy can be read: the one from Google Play first, then a test build. */
    val authorities = listOf("com.xeeshan.manage_everything.share", "com.xeeshan.manage_everything.debug.share")

    sealed interface Result {
        data class Sent(val bytes: Long) : Result
        data class Failed(val message: String) : Result
    }

    /** The installed Manage Everything apps' authorities, [preferred] first. */
    fun sources(context: Context, preferred: String?): List<String> {
        val installed = authorities.filter { context.packageManager.resolveContentProvider(it, 0) != null }
        return listOfNotNull(preferred?.takeIf { it in installed }) + (installed - setOfNotNull(preferred))
    }

    /** Whether Manage Everything at [authority] lets this app read (its small `/meta` answer). */
    fun allowed(context: Context, authority: String): Boolean = try {
        context.contentResolver.query(Uri.parse("content://$authority/meta"), null, null, null, null)?.close()
        true
    } catch (_: SecurityException) {
        false
    }

    /** Copies Manage Everything's data to [file]; throws SecurityException until that app allows this one. */
    fun read(context: Context, authority: String, file: File) {
        val input = context.contentResolver.openInputStream(Uri.parse("content://$authority/copy"))
            ?: throw IOException("Manage Everything gave no copy")
        input.use { i -> file.outputStream().use { o -> i.copyTo(o) } }
        if (file.length() == 0L) throw IOException("Manage Everything gave an empty copy")
    }

    /** POSTs [file] to [address]/api/upload with the upload [code]. */
    fun upload(address: String, code: String, file: File): Result {
        val url = runCatching { URL(address.trimEnd('/') + "/api/upload") }.getOrElse { return Result.Failed("The Pi's address isn't a web address: $address") }
        val sha = MessageDigest.getInstance("SHA-256").let { d ->
            file.inputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } }
            d.digest().joinToString("") { "%02x".format(it) }
        }
        val c = url.openConnection() as HttpURLConnection
        return try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.connectTimeout = 15_000
            c.readTimeout = 120_000
            c.setFixedLengthStreamingMode(file.length())
            c.setRequestProperty("Content-Type", "application/zip")
            c.setRequestProperty("X-Upload-Code", code)
            c.setRequestProperty("X-Sha256", sha)
            c.outputStream.use { o -> file.inputStream().use { it.copyTo(o) } }
            val status = c.responseCode
            if (status == 200) Result.Sent(file.length())
            else Result.Failed(errorText(c) ?: "The Pi answered $status")
        } catch (e: IOException) {
            Result.Failed("Couldn't reach the Pi at $address (${e.message ?: e.javaClass.simpleName}). Is Tailscale on?")
        } finally {
            c.disconnect()
        }
    }

    private fun errorText(c: HttpURLConnection): String? = runCatching {
        val body = c.errorStream?.bufferedReader()?.readText().orEmpty()
        Regex("\"error\"\\s*:\\s*\"([^\"]*)\"").find(body)?.groupValues?.get(1)
    }.getOrNull()

    /** The Pi's status, for "Test": its answer to /api/status, or why there was none. */
    fun status(address: String): Pair<Boolean, String> {
        return try {
            val c = URL(address.trimEnd('/') + "/api/status").openConnection() as HttpURLConnection
            c.connectTimeout = 10_000
            c.readTimeout = 10_000
            try {
                if (c.responseCode != 200) false to "The Pi answered ${c.responseCode}"
                else true to c.inputStream.bufferedReader().readText()
            } finally {
                c.disconnect()
            }
        } catch (e: Exception) {
            false to "Couldn't reach $address (${e.message ?: e.javaClass.simpleName}). Is Tailscale on?"
        }
    }
}
