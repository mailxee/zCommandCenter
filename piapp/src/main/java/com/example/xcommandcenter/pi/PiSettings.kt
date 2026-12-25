package com.example.xcommandcenter.pi

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.security.SecureRandom

/**
 * What the app keeps: whether sending is on, where the copies go (the website and, if wanted, the
 * Pi), their upload codes, and how the last send went.
 */
class PiSettings(context: Context) {
    private val prefs = context.getSharedPreferences("pi", Context.MODE_PRIVATE)

    data class State(
        val enabled: Boolean,
        val address: String,
        val code: String,
        /** When the last copy reached the Pi, in milliseconds; 0 if never. */
        val lastSent: Long,
        /** How the last attempt went, in plain words. */
        val lastResult: String,
        val lastOk: Boolean,
        /** The Manage Everything app the copy comes from (its provider's authority). */
        val source: String?,
        /** Send the two website copies (§2.101) to [siteAddress]. */
        val toSite: Boolean,
        /** Also send the full copy to the Pi at [address], as before. */
        val toPi: Boolean,
        val siteAddress: String,
        /** The website's upload key: the UPLOAD_KEY secret set in Cloudflare. */
        val siteKey: String,
    )

    private val state = MutableStateFlow(read())
    val current: StateFlow<State> = state

    private fun read(): State {
        if (!prefs.contains(CODE)) prefs.edit().putString(CODE, newCode()).apply()
        // A longer key for the website than for the Pi at home: it is on the open internet.
        if (!prefs.contains(SITE_KEY)) prefs.edit().putString(SITE_KEY, newCode(groups = 6)).apply()
        return State(
            enabled = prefs.getBoolean(ENABLED, false),
            address = prefs.getString(ADDRESS, null) ?: DEFAULT_ADDRESS,
            code = prefs.getString(CODE, null).orEmpty(),
            lastSent = prefs.getLong(LAST_SENT, 0),
            lastResult = prefs.getString(LAST_RESULT, null).orEmpty(),
            lastOk = prefs.getBoolean(LAST_OK, false),
            source = prefs.getString(SOURCE, null),
            toSite = prefs.getBoolean(TO_SITE, true),
            toPi = prefs.getBoolean(TO_PI, false),
            siteAddress = prefs.getString(SITE_ADDRESS, null) ?: DEFAULT_SITE,
            siteKey = prefs.getString(SITE_KEY, null).orEmpty(),
        )
    }

    private fun edit(block: android.content.SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(block).apply()
        state.value = read()
    }

    fun setEnabled(on: Boolean) = edit { putBoolean(ENABLED, on) }

    fun setAddress(address: String) = edit { putString(ADDRESS, address.trim()) }

    fun setCode(code: String) = edit { putString(CODE, code.trim()) }

    fun setSource(authority: String) = edit { putString(SOURCE, authority) }

    fun setToSite(on: Boolean) = edit { putBoolean(TO_SITE, on) }

    fun setToPi(on: Boolean) = edit { putBoolean(TO_PI, on) }

    fun setSiteAddress(address: String) = edit { putString(SITE_ADDRESS, address.trim()) }

    fun setSiteKey(key: String) = edit { putString(SITE_KEY, key.trim()) }

    fun recordResult(ok: Boolean, message: String, at: Long = System.currentTimeMillis()) = edit {
        putBoolean(LAST_OK, ok)
        putString(LAST_RESULT, message)
        if (ok) putLong(LAST_SENT, at)
    }

    companion object {
        /** The Pi's name on Tailscale, as zWeather and zCamera use, and this app's port there. */
        const val DEFAULT_ADDRESS = "http://xp3big:8020"

        /** Zeeshan's website, where the copies go since 25 Dec 2026 (§2.101). */
        const val DEFAULT_SITE = "https://zwaheed.com"

        private const val ENABLED = "enabled"
        private const val ADDRESS = "address"
        private const val CODE = "code"
        private const val LAST_SENT = "last_sent"
        private const val LAST_RESULT = "last_result"
        private const val LAST_OK = "last_ok"
        private const val SOURCE = "source"
        private const val TO_SITE = "to_site"
        private const val TO_PI = "to_pi"
        private const val SITE_ADDRESS = "site_address"
        private const val SITE_KEY = "site_key"

        /** Three groups of four, without look-alike letters: "abcd-efgh-jkmn". */
        fun newCode(random: SecureRandom = SecureRandom(), groups: Int = 3): String {
            val a = "abcdefghjkmnpqrstuvwxyz23456789"
            return (0 until groups).joinToString("-") { (0 until 4).map { a[random.nextInt(a.length)] }.joinToString("") }
        }
    }
}
