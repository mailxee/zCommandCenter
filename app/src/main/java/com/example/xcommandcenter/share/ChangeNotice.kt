package com.example.xcommandcenter.share

import android.content.Context
import android.content.Intent
import androidx.room.RoomDatabase
import com.example.xcommandcenter.data.prefs.ShareAccessRepository
import com.example.xcommandcenter.data.prefs.settingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Tells apps the user has allowed (Settings, Data sharing) that the data changed, so the Manage
 * Everything Pi app can send a fresh copy to the Raspberry Pi (§2.94). Only apps that listen for
 * [ACTION] hear it, by an explicit broadcast to their package: this app itself sends nothing anywhere.
 */
class ChangeNotice(
    private val context: Context,
    private val database: RoomDatabase,
    private val access: ShareAccessRepository,
    private val scope: CoroutineScope,
) {
    /** Starts listening for changes while any allowed app listens for them. */
    @OptIn(FlowPreview::class)
    fun start() {
        scope.launch {
            access.allowed.map { apps -> apps.map { it.packageName }.filter(::listens) }.collectLatest { listeners ->
                if (listeners.isEmpty()) return@collectLatest
                changes().debounce(QUIET_MS).collect { send(listeners) }
            }
        }
    }

    private fun listens(pkg: String): Boolean =
        context.packageManager.queryBroadcastReceivers(Intent(ACTION).setPackage(pkg), 0).isNotEmpty()

    /** Every change to the database or the settings, after the state at the start. */
    private suspend fun changes(): Flow<Unit> {
        val tables = withContext(Dispatchers.IO) {
            database.openHelper.readableDatabase.query("SELECT name FROM sqlite_master WHERE type = 'table'").use { c ->
                buildList { while (c.moveToNext()) c.getString(0).takeIf { !it.startsWith("sqlite_") && it != "android_metadata" && it != "room_master_table" }?.let(::add) }
            }
        }
        val db = database.invalidationTracker.createFlow(*tables.toTypedArray(), emitInitialState = false).map { }
        val settings = context.settingsStore.data.drop(1).map { }
        return merge(db, settings)
    }

    private suspend fun send(packages: List<String>) {
        // Still allowed now: a revoked app hears nothing more.
        val allowed = access.allowed.first().map { it.packageName }.toSet()
        packages.filter { it in allowed }.forEach { pkg ->
            context.sendBroadcast(Intent(ACTION).setPackage(pkg).putExtra(EXTRA_AUTHORITY, "${context.packageName}.share"))
        }
    }

    companion object {
        const val ACTION = "com.example.xcommandcenter.action.DATA_CHANGED"

        /** The provider to read the copy from: the debug and release apps each have their own. */
        const val EXTRA_AUTHORITY = "authority"

        /** A burst of changes (typing, a drag on the map) is one notice, this long after the last. */
        const val QUIET_MS = 5_000L
    }
}
