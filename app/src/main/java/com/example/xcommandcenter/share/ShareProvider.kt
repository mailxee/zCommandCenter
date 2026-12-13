package com.example.xcommandcenter.share

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.ParcelFileDescriptor
import android.os.Process
import androidx.core.content.pm.PackageInfoCompat
import com.example.xcommandcenter.XCommandCenterApp
import com.example.xcommandcenter.data.db.AppDatabase
import com.example.xcommandcenter.domain.ShareApp
import kotlinx.coroutines.runBlocking

/**
 * Lets apps the user has allowed read some of the data, read-only: `content://<applicationId>.share/<path>`
 * for each path in [SharePath], each the whole table with Room's column names, plus `/meta`.
 * Projection, selection and sort order are ignored.
 *
 * Signature permissions can't protect it (Play re-signs this app with Google's key), so callers are
 * checked against the list the user keeps in Settings, by package name and signing certificate.
 * A caller not on it gets a [SecurityException] and is listed in Settings as a request.
 */
class ShareProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val context = requireNotNull(context)
        val path = SharePath.of(uri) ?: throw IllegalArgumentException("Unknown path $uri; the paths are ${SharePath.entries.joinToString { "/" + it.path }}")
        checkCaller(context)
        // The container is made in Application.onCreate, which has run by the time a query arrives.
        val container = (context.applicationContext as XCommandCenterApp).container
        return if (path == SharePath.META) meta(context) else path.read(container.shareDao)
    }

    /** Throws unless the calling app is this one or one the user has allowed. */
    private fun checkCaller(context: Context) {
        if (Binder.getCallingUid() == Process.myUid()) return
        val caller = caller(context) ?: throw SecurityException("The calling app could not be identified.")
        val container = (context.applicationContext as XCommandCenterApp).container
        val allowed = runBlocking { container.shareAccessRepository.check(caller) }
        if (!allowed) {
            throw SecurityException(
                "${caller.packageName} may not read this data yet. Open Manage Everything, Settings, Data sharing, and allow it.",
            )
        }
    }

    /** The caller's package (which the system checks belongs to the calling uid), label and certificate fingerprint. */
    private fun caller(context: Context): ShareApp? {
        val packageName = callingPackage ?: return null
        val pm = context.packageManager
        if (pm.getPackagesForUid(Binder.getCallingUid())?.contains(packageName) != true) return null
        return CallerIdentity.of(pm, packageName)
    }

    private fun meta(context: Context): Cursor {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return MatrixCursor(arrayOf("contract_version", "db_version", "app_version", "app_version_code")).apply {
            addRow(arrayOf<Any?>(CONTRACT_VERSION, AppDatabase.VERSION, info.versionName, PackageInfoCompat.getLongVersionCode(info)))
        }
    }

    /**
     * `/copy`: a complete backup with the web app's snapshot (§2.94), streamed as it is written,
     * for the Manage Everything Pi app. Unlike the tables, it holds everything.
     */
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val context = requireNotNull(context)
        require(uri.pathSegments.singleOrNull() == COPY && mode == "r") { "Only /$COPY opens, to read" }
        checkCaller(context)
        val container = (context.applicationContext as XCommandCenterApp).container
        val (read, write) = ParcelFileDescriptor.createReliablePipe()
        Thread {
            ParcelFileDescriptor.AutoCloseOutputStream(write).use { out ->
                runCatching { runBlocking { container.webCopy.write(out) } }.onFailure { write.closeWithError(it.message ?: "Couldn't make the copy") }
            }
        }.start()
        return read
    }

    override fun getType(uri: Uri): String? = if (uri.pathSegments.singleOrNull() == COPY) "application/zip" else SharePath.of(uri)?.let { path ->
        val kind = if (path == SharePath.META) "item" else "dir"
        "vnd.android.cursor.$kind/vnd.${uri.authority}.${path.path}"
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri = throw UnsupportedOperationException(READ_ONLY)

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException(READ_ONLY)

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException(READ_ONLY)

    companion object {
        /**
         * Raise this whenever a shared table or column is renamed or removed (or its meaning
         * changes), so reading apps can tell; added tables and columns don't need it.
         */
        // 2: the goals path is gone (goals became visions in Ideas, read through no path).
        const val CONTRACT_VERSION = 2

        private const val READ_ONLY = "The shared data is read-only."

        /** The path of the whole copy for the Raspberry Pi. */
        const val COPY = "copy"
    }
}
