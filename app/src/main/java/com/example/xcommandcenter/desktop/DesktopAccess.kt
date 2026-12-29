package com.example.xcommandcenter.desktop

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.xcommandcenter.data.prefs.settingsStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** A browser paired with the phone (§2.103): its name (from its user agent) and when it was paired and last seen. */
data class PairedBrowser(val id: String, val name: String, val pairedAt: Long, val seenAt: Long)

/**
 * Who may use desktop access (§2.103), and whether it is on. A browser pairs once with the
 * six-digit code the phone shows; it then holds a random token in a cookie. Only the token's
 * SHA-256 is stored, under `desktop_` settings, which stay on this phone (they are left out of
 * complete backups). A new code is drawn after each pairing and after [MAX_TRIES] wrong ones.
 */
class DesktopAccess(private val context: Context) {
    private val onKey = booleanPreferencesKey("desktop_on")
    private val browsersKey = stringPreferencesKey("desktop_browsers")
    private val random = SecureRandom()

    val enabled: Flow<Boolean> = context.settingsStore.data.map { it[onKey] ?: false }

    suspend fun setEnabled(on: Boolean) {
        context.settingsStore.edit { it[onKey] = on }
    }

    private val _code = MutableStateFlow(newCode())
    /** The code the phone shows for pairing a browser. */
    val code: StateFlow<String> = _code.asStateFlow()
    private var wrong = 0

    val browsers: Flow<List<PairedBrowser>> = context.settingsStore.data.map { decode(it[browsersKey]) }

    /** Pairs a browser that typed [code]; returns its token, or null for a wrong code. */
    suspend fun pair(code: String, name: String, now: Long = System.currentTimeMillis()): String? {
        synchronized(this) {
            if (code.trim() != _code.value) {
                if (++wrong >= MAX_TRIES) {
                    wrong = 0
                    _code.value = newCode()
                }
                return null
            }
            wrong = 0
            _code.value = newCode()
        }
        val token = ByteArray(32).also(random::nextBytes).let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
        val browser = PairedBrowser(hash(token), name.take(80).ifBlank { "Browser" }, now, now)
        context.settingsStore.edit { it[browsersKey] = encode(decode(it[browsersKey]) + browser) }
        return token
    }

    /** Whether [token] is a paired browser's; notes when it was seen, at most once a minute. */
    suspend fun check(token: String?, now: Long = System.currentTimeMillis()): Boolean {
        if (token.isNullOrEmpty()) return false
        val id = hash(token)
        val list = decode(context.settingsStore.data.first()[browsersKey])
        val browser = list.firstOrNull { it.id == id } ?: return false
        if (now - browser.seenAt > 60_000) {
            context.settingsStore.edit { p -> p[browsersKey] = encode(decode(p[browsersKey]).map { if (it.id == id) it.copy(seenAt = now) else it }) }
        }
        return true
    }

    suspend fun forget(id: String) {
        context.settingsStore.edit { p -> p[browsersKey] = encode(decode(p[browsersKey]).filterNot { it.id == id }) }
    }

    /** The phone's certificate, made the first time. */
    fun keyStore() = SelfSignedCert.load(File(context.filesDir, "desktop/certificate.p12"), addresses())

    /** The phone's addresses on the home network (Wi-Fi or Ethernet), IPv4 first. */
    fun addresses(): List<InetAddress> {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return emptyList()
        // Every network, not only the default one: on Wi-Fi without internet, mobile data may be the default.
        @Suppress("DEPRECATION") val networks = cm.allNetworks
        return networks.flatMap { n ->
            val caps = cm.getNetworkCapabilities(n)
            if (caps == null || !(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) emptyList()
            else cm.getLinkProperties(n)?.linkAddresses.orEmpty().map { it.address }
        }.filter { HttpServer.isLocal(it) && !it.isLoopbackAddress && !it.isLinkLocalAddress }
            .sortedBy { if (it is Inet4Address) 0 else 1 }
            .distinct()
    }

    /** "https://192.168.1.23:8443", or null when the phone isn't on Wi-Fi. */
    fun address(): String? = addresses().firstOrNull()?.let { a ->
        val host = if (a is Inet4Address) a.hostAddress else "[${a.hostAddress?.substringBefore('%')}]"
        "https://$host:$PORT"
    }

    private fun newCode(): String = (random.nextInt(900_000) + 100_000).toString()

    private fun hash(token: String): String =
        MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun decode(text: String?): List<PairedBrowser> = runCatching {
        val a = JSONArray(text ?: return emptyList())
        (0 until a.length()).map { i ->
            a.getJSONObject(i).let { PairedBrowser(it.getString("id"), it.optString("name"), it.optLong("paired"), it.optLong("seen")) }
        }
    }.getOrDefault(emptyList())

    private fun encode(list: List<PairedBrowser>): String = JSONArray().apply {
        list.forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("paired", it.pairedAt).put("seen", it.seenAt)) }
    }.toString()

    companion object {
        const val PORT = 8443
        const val MAX_TRIES = 5
    }
}
