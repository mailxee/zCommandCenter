package com.example.xcommandcenter.pi

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileNotFoundException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Sends Manage Everything's two website copies (§2.101) to zwaheed.com: for each level, the pictures
 * the site doesn't have yet, then the copy itself, after which the site drops pictures the copy no
 * longer names. Manage Everything decides what is in each copy; this app only carries it.
 */
object SiteUpload {
    /** The copies, by their name in Manage Everything's paths and in the site's. */
    val levels = listOf("me", "public")

    sealed interface Result {
        data class Sent(val summary: String) : Result
        data class Failed(val message: String, val retry: Boolean) : Result
    }

    /** Reads `/site/<level>` (and its pictures) from [authority] and sends them to [site] with [key]. */
    fun send(context: Context, authority: String, site: String, key: String): Result {
        val base = site.trim().trimEnd('/')
        if (!base.startsWith("https://")) return Result.Failed("The website's address must start with https://", retry = false)
        if (key.isBlank()) return Result.Failed("Type the website's upload key first.", retry = false)
        val parts = mutableListOf<String>()
        for (level in levels) {
            val json = read(context, "content://$authority/site/$level") ?: return Result.Failed("Manage Everything gave no $level copy", retry = false)
            val pictures = pictureNames(String(json))
            val there = when (val r = request("GET", "$base/api/me-copies/$level/pictures", key, null, null)) {
                is Answer.Ok -> runCatching { JSONArray(String(r.body)).let { a -> (0 until a.length()).map(a::getString).toSet() } }.getOrDefault(emptySet())
                is Answer.Problem -> return r.result()
            }
            var sent = 0
            for (name in pictures - there) {
                val bytes = try {
                    read(context, "content://$authority/site/$level/${Uri.encode(name)}")
                } catch (_: FileNotFoundException) {
                    null
                } ?: continue // Not in the images folder on this phone: the site shows it without.
                when (val r = request("PUT", "$base/api/me-copies/$level/pictures/${URLEncoder.encode(name, "UTF-8")}", key, bytes, "image/jpeg")) {
                    is Answer.Ok -> sent++
                    is Answer.Problem -> return r.result()
                }
            }
            when (val r = request("PUT", "$base/api/me-copies/$level/web.json", key, json, "application/json")) {
                is Answer.Ok -> parts += "${if (level == "me") "Me" else "Public"} ${"%.1f".format(json.size / 1_048_576.0)} MB" +
                    if (sent > 0) " and $sent picture${if (sent == 1) "" else "s"}" else ""
                is Answer.Problem -> return r.result()
            }
        }
        return Result.Sent("Sent to the website: " + parts.joinToString(", "))
    }

    /**
     * Checks that [site] answers and takes [key], without sending anything: it asks for the Me copy's
     * picture list, which needs the key. Returns whether it worked and a line to show.
     */
    fun check(site: String, key: String): Pair<Boolean, String> {
        val base = site.trim().trimEnd('/')
        if (!base.startsWith("https://")) return false to "The website's address must start with https://"
        if (key.isBlank()) return false to "Type the website's upload key first."
        return when (val r = request("GET", "$base/api/me-copies/me/pictures", key, null, null, check = true)) {
            is Answer.Ok -> true to "The website answers and accepts your upload key."
            is Answer.Problem -> false to r.message
        }
    }

    /** The picture names a copy lists under "images" (see WebSnapshot in Manage Everything). */
    fun pictureNames(json: String): Set<String> = runCatching {
        val rows = JSONObject(json).optJSONArray("images") ?: return emptySet()
        buildSet { for (i in 0 until rows.length()) rows.getJSONArray(i).getJSONArray(1).let { f -> for (j in 0 until f.length()) add(f.getString(j)) } }
    }.getOrDefault(emptySet())

    private fun read(context: Context, uri: String): ByteArray? =
        context.contentResolver.openInputStream(Uri.parse(uri))?.use { it.readBytes() }

    private sealed interface Answer {
        class Ok(val body: ByteArray) : Answer
        class Problem(val message: String, val retry: Boolean) : Answer {
            fun result() = Result.Failed(message, retry)
        }
    }

    private fun request(method: String, url: String, key: String, body: ByteArray?, type: String?, check: Boolean = false): Answer {
        val c = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (e: Exception) {
            return Answer.Problem("The website's address isn't right: ${e.message}", retry = false)
        }
        return try {
            c.requestMethod = method
            c.connectTimeout = 15_000
            c.readTimeout = 120_000
            c.instanceFollowRedirects = false
            c.setRequestProperty("Authorization", "Bearer ${key.trim()}")
            if (body != null) {
                c.doOutput = true
                c.setFixedLengthStreamingMode(body.size)
                c.setRequestProperty("Content-Type", type)
                c.outputStream.use { it.write(body) }
            }
            when (val status = c.responseCode) {
                in 200..299 -> Answer.Ok(c.inputStream.use { it.readBytes() })
                401, 403 -> Answer.Problem("The website refused the upload key. Check it matches the one in Cloudflare.", retry = false)
                503 -> Answer.Problem("The website has no UPLOAD_KEY yet: add it in Cloudflare as a Secret.", retry = false)
                404 -> Answer.Problem(
                    if (check) "The website has no upload page yet: its latest deployment may not have finished." else "The website answered 404",
                    retry = false,
                )
                else -> Answer.Problem("The website answered $status" + (errorText(c)?.let { ": $it" } ?: ""), retry = status >= 500)
            }
        } catch (e: IOException) {
            Answer.Problem("Couldn't reach the website (${e.message ?: e.javaClass.simpleName}).", retry = true)
        } finally {
            c.disconnect()
        }
    }

    private fun errorText(c: HttpURLConnection): String? = runCatching {
        c.errorStream?.bufferedReader()?.readText()?.take(200)?.trim()?.takeIf { it.isNotEmpty() }
    }.getOrNull()
}
