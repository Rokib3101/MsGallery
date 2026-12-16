package com.msgallery.app.data

import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Point
import android.os.Build
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.util.Size
import com.msgallery.app.R
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.FileNotFoundException

/**
 * Makes "Ms Gallery" show up in Android's file / photo picker ("Open from" list), so other apps
 * (a browser's upload button, for example) can pick photos and videos straight from it.
 *
 * Document ids: "root" (top), "album:<bucketId>" (a folder; -1 = all media), "item:<image|video>:<id>".
 * Read-only. Albums you hid in Ms Gallery are not offered, and with App lock on nothing is offered.
 */
class GalleryDocumentsProvider : DocumentsProvider() {

    private val ctx get() = context!!

    override fun onCreate(): Boolean = true

    private fun settings(): Settings = runBlocking { SettingsStore(ctx).settings.first() }

    private fun media(): List<MediaItem> {
        val s = settings()
        if (s.appLock) return emptyList()
        return try {
            runBlocking { MediaRepository(ctx).loadMedia() }.filter { it.bucketId !in s.hiddenAlbums }
        } catch (e: Exception) {
            emptyList() // permission not granted yet
        }
    }

    // --- Roots ---------------------------------------------------------------------------------

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val c = MatrixCursor(projection ?: DEFAULT_ROOT_PROJECTION)
        if (settings().appLock) return c // keep a locked gallery out of the picker
        c.newRow().apply {
            add(Root.COLUMN_ROOT_ID, ROOT_ID)
            add(Root.COLUMN_DOCUMENT_ID, ROOT_DOC)
            add(Root.COLUMN_TITLE, ctx.getString(R.string.app_name))
            add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
            add(Root.COLUMN_FLAGS, Root.FLAG_LOCAL_ONLY)
            add(Root.COLUMN_MIME_TYPES, "image/*\nvideo/*")
        }
        return c
    }

    // --- Documents -----------------------------------------------------------------------------

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val c = MatrixCursor(projection ?: DEFAULT_DOC_PROJECTION)
        when {
            documentId == ROOT_DOC -> addFolder(c, ROOT_DOC, ctx.getString(R.string.app_name), 0)
            documentId.startsWith("album:") -> {
                val bucket = documentId.removePrefix("album:").toLongOrNull() ?: throw FileNotFoundException(documentId)
                val items = media()
                addFolder(c, documentId, albumName(bucket, items), 0)
            }
            else -> addFile(c, findItem(documentId) ?: throw FileNotFoundException(documentId))
        }
        return c
    }

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val c = MatrixCursor(projection ?: DEFAULT_DOC_PROJECTION)
        val items = media()
        when {
            parentDocumentId == ROOT_DOC -> {
                if (items.isNotEmpty()) addFolder(c, "album:-1", "All media", items.maxOf { it.dateModified } * 1000)
                items.groupBy { it.bucketId }.entries
                    .sortedByDescending { e -> e.value.maxOf { it.dateModified } }
                    .forEach { (bucket, list) ->
                        addFolder(c, "album:$bucket", list.first().bucketName, list.maxOf { it.dateModified } * 1000)
                    }
            }
            parentDocumentId.startsWith("album:") -> {
                val bucket = parentDocumentId.removePrefix("album:").toLongOrNull() ?: -1L
                items.filter { bucket == -1L || it.bucketId == bucket }
                    .sortedByDescending { it.dateModified }
                    .forEach { addFile(c, it) }
            }
            else -> throw FileNotFoundException(parentDocumentId)
        }
        return c
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean = when {
        parentDocumentId == ROOT_DOC -> true
        parentDocumentId.startsWith("album:") -> {
            val bucket = parentDocumentId.removePrefix("album:").toLongOrNull()
            val item = findItem(documentId)
            item != null && (bucket == -1L || item.bucketId == bucket)
        }
        else -> false
    }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("Ms Gallery shares files read-only")
        val item = findItem(documentId) ?: throw FileNotFoundException(documentId)
        return ctx.contentResolver.openFileDescriptor(item.uri, "r", signal)
            ?: throw FileNotFoundException(documentId)
    }

    override fun openDocumentThumbnail(
        documentId: String,
        sizeHint: Point,
        signal: CancellationSignal?,
    ): AssetFileDescriptor {
        val item = findItem(documentId) ?: throw FileNotFoundException(documentId)
        val bmp: Bitmap? = try {
            if (Build.VERSION.SDK_INT >= 29) {
                ctx.contentResolver.loadThumbnail(item.uri, Size(sizeHint.x, sizeHint.y), signal)
            } else if (!item.isVideo) {
                BitmapOps.decode(ctx, item.uri, maxOf(sizeHint.x, sizeHint.y))
            } else null
        } catch (e: Exception) {
            null
        }
        if (bmp == null) throw FileNotFoundException(documentId)
        val file = File.createTempFile("thumb", ".jpg", ctx.cacheDir)
        try {
            file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            return AssetFileDescriptor(pfd, 0, AssetFileDescriptor.UNKNOWN_LENGTH)
        } finally {
            file.delete() // the open descriptor keeps working after the file is unlinked
        }
    }

    // --- Helpers -------------------------------------------------------------------------------

    private fun findItem(documentId: String): MediaItem? {
        val parts = documentId.split(':')
        if (parts.size != 3 || parts[0] != "item") return null
        val id = parts[2].toLongOrNull() ?: return null
        val video = parts[1] == "video"
        return media().firstOrNull { it.id == id && it.isVideo == video }
    }

    private fun albumName(bucket: Long, items: List<MediaItem>): String =
        if (bucket == -1L) "All media" else items.firstOrNull { it.bucketId == bucket }?.bucketName ?: "Folder"

    private fun addFolder(c: MatrixCursor, id: String, name: String, modifiedMs: Long) {
        c.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, id)
            add(Document.COLUMN_DISPLAY_NAME, name)
            add(Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR)
            add(Document.COLUMN_SIZE, null)
            add(Document.COLUMN_LAST_MODIFIED, modifiedMs)
            add(Document.COLUMN_FLAGS, 0)
        }
    }

    private fun addFile(c: MatrixCursor, item: MediaItem) {
        c.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, "item:${if (item.isVideo) "video" else "image"}:${item.id}")
            add(Document.COLUMN_DISPLAY_NAME, item.name)
            add(Document.COLUMN_MIME_TYPE, item.mimeType.ifBlank { if (item.isVideo) "video/*" else "image/*" })
            add(Document.COLUMN_SIZE, item.size)
            add(Document.COLUMN_LAST_MODIFIED, item.dateModified * 1000)
            add(Document.COLUMN_FLAGS, Document.FLAG_SUPPORTS_THUMBNAIL)
        }
    }

    private companion object {
        const val ROOT_ID = "msgallery"
        const val ROOT_DOC = "root"
        val DEFAULT_ROOT_PROJECTION = arrayOf(
            Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_ICON,
            Root.COLUMN_FLAGS, Root.COLUMN_MIME_TYPES,
        )
        val DEFAULT_DOC_PROJECTION = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS,
        )
    }
}
