package com.example.xcommandcenter.data.web

import android.content.Context
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.example.xcommandcenter.data.backup.CompleteBackup
import com.example.xcommandcenter.data.dao.LinkDao
import com.example.xcommandcenter.data.prefs.settingsStore
import com.example.xcommandcenter.data.repository.ImageRepository
import com.example.xcommandcenter.data.repository.LevelRepository
import com.example.xcommandcenter.data.repository.LinkRepository
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.Visibility
import kotlinx.coroutines.flow.first
import java.io.OutputStream

/**
 * The copies the Manage Everything Pi app sends on: to the Raspberry Pi, a complete backup with the
 * web app's snapshot ([WebSnapshot]) inside (§2.94); to the website, the snapshot cut down for one
 * level of viewer, with its pictures read one by one (§2.101). Read through
 * [com.example.xcommandcenter.share.ShareProvider].
 */
class WebCopy(
    private val context: Context,
    private val dao: LinkDao,
    private val links: LinkRepository,
    private val backup: CompleteBackup,
    private val levels: LevelRepository,
    private val images: ImageRepository,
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

    /** The complete backup with the snapshot as [WebSnapshot.ENTRY], for the Pi. */
    suspend fun write(out: OutputStream) {
        val web = WebSnapshot.encode(snapshot()).toByteArray()
        backup.write(out, mapOf(WebSnapshot.ENTRY to web))
    }

    /** The website's snapshot for viewers at [level], with the file names of the pictures they may see. */
    suspend fun forSite(level: Visibility): WebSnapshot.Data {
        val d = snapshot()
        val pictures = images.all().groupBy({ ItemRef(it.ownerType, it.ownerId) }, { it.fileName })
        return WebFilter.cut(d, WebFilter.levels(d, levels.chosenNow()), level, pictures)
    }

    /** [forSite] as JSON. */
    suspend fun writeSite(level: Visibility, out: OutputStream) {
        out.write(WebSnapshot.encode(forSite(level)).toByteArray())
    }

    /**
     * Picture [fileName], smaller, for viewers at [level]; null unless it belongs to an item they may
     * see (so the website can never be handed another one) and is in the images folder.
     */
    suspend fun sitePicture(level: Visibility, fileName: String): ByteArray? {
        if (fileName !in forSite(level).images.values.flatten()) return null
        return images.webJpeg(fileName)
    }
}
