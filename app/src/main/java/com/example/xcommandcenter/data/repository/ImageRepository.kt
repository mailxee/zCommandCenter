package com.example.xcommandcenter.data.repository

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.provider.DocumentsContract
import android.util.LruCache
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.xcommandcenter.data.dao.ImageDao
import com.example.xcommandcenter.data.entity.ImageEntity
import com.example.xcommandcenter.data.prefs.settingsStore
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Images kept with people, ideas and notes (§2.100). Each is shrunk to [MAX_SIDE] pixels on its
 * longest side and saved as a JPEG in the images folder the user chose (in Documents, say), named
 * for its owner ("idea-12-a3f9c1.jpg"); the database says whose it is. Files are found by name in
 * the folder, so a folder chosen again (after a reinstall, or a restore) finds them.
 */
class ImageRepository(
    private val context: Context,
    private val dao: ImageDao,
    /** The image files the recycle bin would bring back; those are kept by [sweep]. */
    private val inBin: suspend () -> Set<String>,
) {
    /** Why an image couldn't be added or shown. */
    class ImageException(message: String) : Exception(message)

    private val folderKey = stringPreferencesKey(FOLDER_KEY)

    /** The images folder, as a tree URI; null until one is chosen. */
    val folder: Flow<String?> = context.settingsStore.data.map { it[folderKey] }

    fun observeFor(ref: ItemRef): Flow<List<ImageEntity>> = dao.observeFor(ref.type, ref.id)

    /** How many images each item has, for the cards. */
    val counts: Flow<Map<ItemRef, Int>> = dao.observeCounts().map { list -> list.associate { ItemRef(it.ownerType, it.ownerId) to it.total } }

    /** Records [image] without a file being written; for tests. */
    @androidx.annotation.VisibleForTesting
    internal suspend fun insertRow(image: ImageEntity): Long = dao.insert(image)

    /** Keeps access to [tree] across restarts and makes it the images folder. */
    suspend fun setFolder(tree: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        context.contentResolver.takePersistableUriPermission(tree, flags)
        val old = folder.first()
        if (old != null && old != tree.toString()) {
            runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(old), flags) }
        }
        context.settingsStore.edit { it[folderKey] = tree.toString() }
        index.withLock { names = null }
    }

    /** Whether the images folder is chosen and the app may still write to it. */
    suspend fun hasFolder(): Boolean {
        val f = folder.first() ?: return false
        val uri = Uri.parse(f)
        return context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
    }

    /**
     * Shrinks the picture at [source] and saves it with [owner], after its other images. Throws
     * [ImageException] when there is no folder to save in or the picture can't be read.
     */
    suspend fun add(owner: ItemRef, source: Uri): ImageEntity = withContext(Dispatchers.IO) {
        if (!hasFolder()) throw ImageException("Choose a folder for images first.")
        val jpeg = shrink(source) ?: throw ImageException("That picture couldn't be read.")
        val name = "${owner.type.name.lowercase()}-${owner.id}-${java.lang.Long.toHexString(System.nanoTime() xor (Math.random() * Long.MAX_VALUE).toLong()).takeLast(6)}.jpg"
        val stored = write(name, jpeg)
        val image = ImageEntity(ownerType = owner.type, ownerId = owner.id, fileName = stored, position = dao.nextPosition(owner.type, owner.id))
        image.copy(id = dao.insert(image))
    }

    /**
     * The picture of [image], at most about [size] pixels on its longest side (a thumbnail, or the
     * screen for the full view); null when its file isn't in the folder.
     */
    suspend fun load(image: ImageEntity, size: Int): Bitmap? = withContext(Dispatchers.IO) {
        val cacheKey = "${image.fileName}@$size"
        cache.get(cacheKey)?.let { return@withContext it }
        val uri = uriOf(image.fileName) ?: return@withContext null
        val bitmap = runCatching { decode(uri, size) }.getOrNull() ?: return@withContext null
        cache.put(cacheKey, bitmap)
        bitmap
    }

    /** The file of [image] in the folder, for sharing or backing up; null when it isn't there. */
    suspend fun uriOf(fileName: String): Uri? = withContext(Dispatchers.IO) {
        files()[fileName] ?: run {
            // Added since the folder was last listed, perhaps from elsewhere: list it again.
            index.withLock { names = null }
            files()[fileName]
        }
    }

    /** The image files that items or the recycle bin name: what a backup carries and [sweep] keeps. */
    suspend fun keptNames(): Set<String> = dao.fileNames().toHashSet() + inBin()

    /** Every image row, in each owner's order, for the website's copies (§2.101). */
    suspend fun all(): List<ImageEntity> = dao.getAll().sortedWith(compareBy({ it.ownerType }, { it.ownerId }, { it.position }, { it.id }))

    /**
     * Image [fileName] as a smaller JPEG for the website (§2.101): at most [side] pixels on its
     * longest side; null when the file isn't in the folder or can't be read.
     */
    suspend fun webJpeg(fileName: String, side: Int = WEB_SIDE): ByteArray? = withContext(Dispatchers.IO) {
        val uri = uriOf(fileName) ?: return@withContext null
        val bitmap = runCatching { decode(uri, side) }.getOrNull() ?: return@withContext null
        val longest = max(bitmap.width, bitmap.height)
        val scaled = if (longest > side) {
            val f = side.toFloat() / longest
            Bitmap.createScaledBitmap(bitmap, (bitmap.width * f).roundToInt().coerceAtLeast(1), (bitmap.height * f).roundToInt().coerceAtLeast(1), true)
        } else bitmap
        ByteArrayOutputStream().use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, WEB_QUALITY, out)
            out.toByteArray()
        }
    }

    /** Every image file in the folder by name. */
    suspend fun files(): Map<String, Uri> = withContext(Dispatchers.IO) {
        index.withLock {
            names ?: run {
                val f = folder.first() ?: return@withLock emptyMap()
                runCatching { list(Uri.parse(f)) }.getOrDefault(emptyMap()).also { names = it }
            }
        }
    }

    /**
     * Writes [bytes] as [name] in the folder (a restore, §2.100), replacing nothing: a file of that
     * name already there is kept. Returns the name it is under.
     */
    suspend fun putFile(name: String, bytes: ByteArray): String = withContext(Dispatchers.IO) {
        if (files().containsKey(name)) name else write(name, bytes)
    }

    /**
     * Deletes the files in the folder that are images of this app (by their names) but that no
     * item has, nor any entry in the recycle bin. Other files are never touched.
     */
    suspend fun sweep() = withContext(Dispatchers.IO) {
        if (!hasFolder()) return@withContext
        val used = dao.fileNames().toHashSet() + inBin()
        index.withLock { names = null }
        files().filter { (name, _) -> OURS.matches(name) && name !in used }.forEach { (_, uri) ->
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
        }
        index.withLock { names = null }
    }

    // The folder's files by name, listed once and kept until something changes.
    private val index = Mutex()
    private var names: Map<String, Uri>? = null
    private val cache = object : LruCache<String, Bitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    private fun list(tree: Uri): Map<String, Uri> {
        val parent = DocumentsContract.getTreeDocumentId(tree)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
        val result = HashMap<String, Uri>()
        context.contentResolver.query(
            children,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) result[c.getString(1)] = DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
        }
        return result
    }

    private suspend fun write(name: String, bytes: ByteArray): String {
        val tree = Uri.parse(folder.first() ?: throw ImageException("Choose a folder for images first."))
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val resolver = context.contentResolver
        val doc = try {
            DocumentsContract.createDocument(resolver, parent, "image/jpeg", name)
        } catch (e: Exception) {
            throw ImageException("The images folder can't be written to. Choose it again in Settings.")
        } ?: throw ImageException("The images folder can't be written to. Choose it again in Settings.")
        resolver.openOutputStream(doc, "w")?.use { it.write(bytes) } ?: throw ImageException("The image couldn't be saved.")
        // The folder's app may have renamed it ("x (1).jpg") if the name was taken.
        val stored = resolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: name
        index.withLock { names = names?.plus(stored to doc) }
        return stored
    }

    /** The picture at [source], turned upright and no more than [MAX_SIDE] on its longest side, as JPEG. */
    private fun shrink(source: Uri): ByteArray? {
        val bitmap = decode(source, MAX_SIDE) ?: return null
        val longest = max(bitmap.width, bitmap.height)
        val scaled = if (longest > MAX_SIDE) {
            val f = MAX_SIDE.toFloat() / longest
            Bitmap.createScaledBitmap(bitmap, (bitmap.width * f).roundToInt().coerceAtLeast(1), (bitmap.height * f).roundToInt().coerceAtLeast(1), true)
        } else bitmap
        return ByteArrayOutputStream().use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
            out.toByteArray()
        }
    }

    /** Decodes [uri] at about [size] pixels on its longest side, turned as the camera held it. */
    private fun decode(uri: Uri, size: Int): Bitmap? {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= size) sample *= 2
        val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
        val rotation = runCatching {
            resolver.openInputStream(uri)?.use { input ->
                when (ExifInterface(input).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            }
        }.getOrNull() ?: 0f
        if (rotation == 0f) return bitmap
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(rotation) }, true)
    }

    companion object {
        /** The settings key of the folder; kept on the phone, not restored from a backup (the folder grant is the install's). */
        const val FOLDER_KEY = "images_folder"

        /** Pixels on a picture's longest side, once shrunk. */
        const val MAX_SIDE = 2000
        private const val QUALITY = 85

        /** The website's pictures (§2.101): smaller, as they are sent over the phone's data. */
        const val WEB_SIDE = 1200
        private const val WEB_QUALITY = 80

        /** The names this app gives its images ("idea-12-a3f9c1.jpg"), possibly with " (1)" added. */
        val OURS = Regex("""^(${ItemType.entries.joinToString("|") { it.name.lowercase() }})-\d+-[0-9a-f]+( \(\d+\))?\.jpg$""")
    }
}
