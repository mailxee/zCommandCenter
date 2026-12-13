package com.example.xcommandcenter.pi

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.security.SecureRandom

/** What the app keeps: where the Pi is, the upload code, whether sending is on, and how the last send went. */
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
    )

    private val state = MutableStateFlow(read())
    val current: StateFlow<State> = state

    private fun read(): State {
        if (!prefs.contains(CODE)) prefs.edit().putString(CODE, newCode()).apply()
        return State(
            enabled = prefs.getBoolean(ENABLED, false),
            address = prefs.getString(ADDRESS, null) ?: DEFAULT_ADDRESS,
            code = prefs.getString(CODE, null).orEmpty(),
            lastSent = prefs.getLong(LAST_SENT, 0),
            lastResult = prefs.getString(LAST_RESULT, null).orEmpty(),
            lastOk = prefs.getBoolean(LAST_OK, false),
            source = prefs.getString(SOURCE, null),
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

    fun recordResult(ok: Boolean, message: String, at: Long = System.currentTimeMillis()) = edit {
        putBoolean(LAST_OK, ok)
        putString(LAST_RESULT, message)
        if (ok) putLong(LAST_SENT, at)
    }

    companion object {
        /** The Pi's name on Tailscale, as zWeather and zCamera use, and this app's port there. */
        const val DEFAULT_ADDRESS = "http://xp3big:8020"

        private const val ENABLED = "enabled"
        private const val ADDRESS = "address"
        private const val CODE = "code"
        private const val LAST_SENT = "last_sent"
        private const val LAST_RESULT = "last_result"
        private const val LAST_OK = "last_ok"
        private const val SOURCE = "source"

        /** Three groups of four, without look-alike letters: "abcd-efgh-jkmn". */
        fun newCode(random: SecureRandom = SecureRandom()): String {
            val a = "abcdefghjkmnpqrstuvwxyz23456789"
            return (0 until 3).joinToString("-") { (0 until 4).map { a[random.nextInt(a.length)] }.joinToString("") }
        }
    }
}
