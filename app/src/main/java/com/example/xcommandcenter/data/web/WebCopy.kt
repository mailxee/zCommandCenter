package com.example.xcommandcenter.data.web

import android.content.Context
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.example.xcommandcenter.data.backup.CompleteBackup
import com.example.xcommandcenter.data.dao.LinkDao
import com.example.xcommandcenter.data.prefs.settingsStore
import com.example.xcommandcenter.data.repository.LinkRepository
import kotlinx.coroutines.flow.first
import java.io.OutputStream

/**
 * The copy the Manage Everything Pi app sends to the Raspberry Pi (§2.95): a complete backup with
 * the web app's snapshot ([WebSnapshot]) inside, read through [com.example.xcommandcenter.share.ShareProvider].
 */
class WebCopy(
    private val context: Context,
    private val dao: LinkDao,
    private val links: LinkRepository,
    private val backup: CompleteBackup,
) {
    suspend fun snapshot(now: Long = System.currentTimeMillis()): WebSnapshot.Data {
        val prefs = context.settingsStore.data.first()
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
        return WebSnapshot.Data(
            made = now,
            appVersion = version,
            texts = WebSnapshot.Keys.texts.mapNotNull { k -> prefs[stringPreferencesKey(k)]?.let { k to it } }.toMap(),
            sets = WebSnapshot.Keys.sets.mapNotNull { k -> prefs[stringSetPreferencesKey(k)]?.let { k to it } }.toMap(),
            index = dao.observeIndex().first(),
            links = dao.observeAll().first(),
            ideas = dao.observeIdeas().first(),
            chapterBooks = dao.observeChapterBooks().first(),
            planParents = dao.observePlanParents().first(),
            plans = dao.observePlanTree().first(),
            kept = dao.observeKept().first(),
            labels = dao.observeLabels().first(),
            explanations = links.explanations.first(),
            details = links.details.first(),
        )
    }

    /** The complete backup with the snapshot as [WebSnapshot.ENTRY]. */
    suspend fun write(out: OutputStream) {
        val web = WebSnapshot.encode(snapshot()).toByteArray()
        backup.write(out, mapOf(WebSnapshot.ENTRY to web))
    }
}
