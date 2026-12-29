package com.example.xcommandcenter.desktop

import android.content.Context
import com.example.xcommandcenter.AppContainer
import com.example.xcommandcenter.data.db.AppDatabase
import com.example.xcommandcenter.data.prefs.settingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/** Whether desktop access is serving, and at which address; [error] when it couldn't start. */
data class DesktopStatus(val running: Boolean = false, val address: String? = null, val error: String? = null)

/**
 * Desktop access's server while [DesktopService] runs (§2.103): the HTTPS server, the API, and a
 * number that goes up with every change to the data or the settings, so the browser knows to
 * reload what it shows.
 */
class DesktopServer(
    private val context: Context,
    private val container: AppContainer,
    private val database: AppDatabase,
    private val scope: CoroutineScope,
) {
    private val access get() = container.desktopAccess
    private var server: HttpServer? = null
    private var watching: Job? = null
    private val version = AtomicLong(System.currentTimeMillis())
    private val changedAt = AtomicLong(System.currentTimeMillis())

    private val _status = MutableStateFlow(DesktopStatus())
    val status: StateFlow<DesktopStatus> = _status.asStateFlow()

    @Synchronized
    fun start() {
        if (server != null) {
            _status.value = _status.value.copy(address = access.address())
            return
        }
        try {
            val ssl = SelfSignedCert.sslContext(access.keyStore())
            val api = DesktopApi(
                container, access, { version.get() },
                { name -> runCatching { context.assets.open("desktop/$name").use { it.readBytes() } }.getOrNull() },
                { changedAt.get() }, context.cacheDir,
            )
            server = HttpServer(DesktopAccess.PORT, ssl, api::handle).also { it.start() }
            watching = scope.launch { changes().collect { version.incrementAndGet(); changedAt.set(System.currentTimeMillis()) } }
            _status.value = DesktopStatus(true, access.address())
        } catch (e: Exception) {
            server = null
            _status.value = DesktopStatus(false, null, "Desktop access couldn't start: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    @Synchronized
    fun stop() {
        watching?.cancel()
        watching = null
        server?.stop()
        server = null
        _status.value = DesktopStatus()
    }

    /** Every change to the database or the settings. */
    private suspend fun changes() = withContext(Dispatchers.IO) {
        val tables = database.openHelper.readableDatabase.query("SELECT name FROM sqlite_master WHERE type = 'table'").use { c ->
            buildList { while (c.moveToNext()) c.getString(0).takeIf { !it.startsWith("sqlite_") && it != "android_metadata" && it != "room_master_table" }?.let(::add) }
        }
        merge(
            database.invalidationTracker.createFlow(*tables.toTypedArray(), emitInitialState = false).map { },
            context.settingsStore.data.drop(1).map { },
        )
    }
}
