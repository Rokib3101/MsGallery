package com.msgallery.app.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Reads and modifies photos/videos through MediaStore (no raw file paths needed on modern Android). */
class MediaRepository(private val context: Context) {

    private val resolver get() = context.contentResolver

    suspend fun loadMedia(): List<MediaItem> = withContext(Dispatchers.IO) {
        query(video = false, trashed = false) + query(video = true, trashed = false)
    }

    /** Items in the system trash (Android 11+ only). */
    suspend fun loadTrash(): List<MediaItem> = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= 30) {
            (query(video = false, trashed = true) + query(video = true, trashed = true))
                .sortedByDescending { it.dateModified }
        } else {
            emptyList()
        }
    }

    @Suppress("DEPRECATION")
    private fun query(video: Boolean, trashed: Boolean): List<MediaItem> {
        val base = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        else MediaStore.Images.Media.EXTERNAL_CONTENT_URI

        val columns = mutableListOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.BUCKET_ID,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Images.Media.DATE_MODIFIED,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT,
            MediaStore.Images.Media.MIME_TYPE,
        )
        if (video) columns += MediaStore.Video.Media.DURATION
        columns += MediaStore.Images.Media.DATE_TAKEN
        columns += if (Build.VERSION.SDK_INT >= 29) MediaStore.Images.Media.RELATIVE_PATH
        else MediaStore.Images.Media.DATA
        if (Build.VERSION.SDK_INT >= 29) {
            // Needed to know whether the file is on the SD card or on internal storage.
            columns += MediaStore.Images.Media.DATA
            columns += MediaStore.MediaColumns.VOLUME_NAME
        }

        val cursor = if (trashed && Build.VERSION.SDK_INT >= 30) {
            val args = Bundle().apply {
                putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY)
            }
            resolver.query(base, columns.toTypedArray(), args, null)
        } else {
            resolver.query(base, columns.toTypedArray(), null, null, null)
        }

        val items = ArrayList<MediaItem>()
        cursor?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val iName = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val iBucket = c.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_ID)
            val iBucketName = c.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
            val iDate = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)
            val iSize = c.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
            val iW = c.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
            val iH = c.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)
            val iMime = c.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
            val iDur = if (video) c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION) else -1
            val iTaken = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
            val iPath = c.getColumnIndexOrThrow(
                if (Build.VERSION.SDK_INT >= 29) MediaStore.Images.Media.RELATIVE_PATH
                else MediaStore.Images.Media.DATA
            )

            val iData = c.getColumnIndex(MediaStore.Images.Media.DATA)
            val iVol = if (Build.VERSION.SDK_INT >= 29) c.getColumnIndex(MediaStore.MediaColumns.VOLUME_NAME) else -1

            while (c.moveToNext()) {
                val id = c.getLong(iId)
                val fileName = c.getString(iName) ?: ""
                val rel = relativeFrom(c.getString(iPath))
                items += MediaItem(
                    id = id,
                    uri = ContentUris.withAppendedId(base, id),
                    name = c.getString(iName) ?: "",
                    bucketId = c.getLong(iBucket),
                    bucketName = c.getString(iBucketName) ?: "Unknown",
                    isVideo = video,
                    dateModified = c.getLong(iDate),
                    size = c.getLong(iSize),
                    width = c.getInt(iW),
                    height = c.getInt(iH),
                    durationMs = if (iDur >= 0) c.getLong(iDur) else 0L,
                    mimeType = c.getString(iMime) ?: if (video) "video/*" else "image/*",
                    relativePath = rel,
                    volumeRoot = volumeRootOf(if (iData >= 0) c.getString(iData) else null, rel, fileName),
                    volumeName = (if (iVol >= 0) c.getString(iVol) else null) ?: "external_primary",
                    // Files without EXIF/camera info have no "taken" date: use the modified date.
                    dateTaken = c.getLong(iTaken).takeIf { it > 0 } ?: (c.getLong(iDate) * 1000),
                )
            }
        }
        return items
    }

    /** Android 10+ gives "DCIM/Camera/" directly; older versions give a full file path. */
    private fun relativeFrom(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        if (Build.VERSION.SDK_INT >= 29) return raw
        val root = Environment.getExternalStorageDirectory().absolutePath + "/"
        val parent = File(raw).parent ?: return ""
        val withSlash = "$parent/"
        if (withSlash.startsWith(root)) return withSlash.removePrefix(root)
        // SD card: /storage/1A2B-3C4D/Folder/
        return Regex("^/storage/[^/]+/").find(withSlash)?.let { withSlash.removePrefix(it.value) } ?: ""
    }

    private fun primaryRoot(): String = Environment.getExternalStorageDirectory().absolutePath

    /** "/storage/1A2B-3C4D" for a file on the SD card, "/storage/emulated/0" for internal storage. */
    private fun volumeRootOf(data: String?, rel: String, name: String): String {
        if (data.isNullOrEmpty()) return primaryRoot()
        val tail = "/$rel$name"
        if (data.endsWith(tail)) return data.removeSuffix(tail)
        val dir = (File(data).parent ?: return primaryRoot()) + "/"
        return if (rel.isNotEmpty() && dir.endsWith(rel)) dir.removeSuffix(rel).trimEnd('/') else primaryRoot()
    }

    /** Storage volume the copy will be written to: the chosen folder's volume (SD card or internal). */
    fun destinationRoot(item: MediaItem, target: FolderTarget): String =
        target.volumeRoot ?: item.volumeRoot.ifEmpty { primaryRoot() }

    private fun destinationVolumeName(item: MediaItem, target: FolderTarget): String =
        target.volumeName ?: item.volumeName.ifEmpty { "external_primary" }

    // --- Copy / move ----------------------------------------------------------------------

    /**
     * The folder (relative to storage root, with trailing slash) this item will land in.
     * With "All files access" (or before Android 10) any existing folder works. Otherwise Android only
     * lets MediaStore put photos under DCIM or Pictures and videos under DCIM or Movies, so any other
     * folder falls back to Pictures/<name> or Movies/<name>.
     */
    fun destinationPath(item: MediaItem, target: FolderTarget): String {
        val path = target.relativePath
        if (path != null && path.isNotEmpty()) {
            val roots = if (item.isVideo) listOf("DCIM", "Movies") else listOf("DCIM", "Pictures")
            val normalised = path.trimEnd('/') + "/"
            if (Build.VERSION.SDK_INT < 29 || hasFullAccess() || roots.any { normalised.startsWith("$it/") }) {
                return normalised
            }
        }
        val root = if (item.isVideo) "Movies" else "Pictures"
        return "$root/${target.name}/"
    }

    /** Copies each item into [target]. Returns the source items that were copied successfully. */
    suspend fun copyTo(items: List<MediaItem>, target: FolderTarget): List<MediaItem> =
        withContext(Dispatchers.IO) { items.filter { copyOne(it, target) } }

    /**
     * With "All files access" the copy is written straight into the chosen folder (MediaStore would refuse
     * folders outside Pictures / DCIM / Movies) and the media scanner is told about it before we return,
     * so the next refresh already lists it.
     */
    private fun copyOneDirect(item: MediaItem, target: FolderTarget): Boolean {
        val dir = File(destinationRoot(item, target), destinationPath(item, target))
        if (!dir.isDirectory && !dir.mkdirs()) return false

        val ext = item.name.substringAfterLast('.', "")
        val stem = if (ext.isEmpty()) item.name else item.name.substringBeforeLast('.')
        var out = File(dir, item.name)
        var n = 1
        while (out.exists()) {
            out = File(dir, if (ext.isEmpty()) "$stem $n" else "$stem $n.$ext")
            n++
        }

        return try {
            val input = resolver.openInputStream(item.uri) ?: return false
            input.use { source -> out.outputStream().use { source.copyTo(it) } }
            // Keep the original date so the copy sorts where the photo really belongs.
            out.setLastModified(item.dateModified * 1000)
            scanAndWait(out.absolutePath)
            true
        } catch (e: Exception) {
            out.delete()
            false
        }
    }

    private fun scanAndWait(path: String) {
        val done = java.util.concurrent.CountDownLatch(1)
        android.media.MediaScannerConnection.scanFile(context, arrayOf(path), null) { _, _ -> done.countDown() }
        done.await(10, java.util.concurrent.TimeUnit.SECONDS)
    }

    @Suppress("DEPRECATION")
    private fun copyOne(item: MediaItem, target: FolderTarget): Boolean {
        if (hasFullAccess()) return copyOneDirect(item, target)
        val volume = destinationVolumeName(item, target)
        val collection = if (Build.VERSION.SDK_INT < 29) {
            if (item.isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        } else if (item.isVideo) MediaStore.Video.Media.getContentUri(volume)
        else MediaStore.Images.Media.getContentUri(volume)
        val relPath = destinationPath(item, target)

        var legacyFile: File? = null
        val legacyDir = if (Build.VERSION.SDK_INT < 29) {
            File(destinationRoot(item, target), relPath).apply { mkdirs() }
        } else null
        // A file with the same name is already there: use "Name 1", "Name 2", ... instead of Android's "Name (1)".
        val fileName = uniqueName(item.name, relPath, legacyDir, collection)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, item.mimeType)
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            } else {
                val file = File(legacyDir, fileName)
                legacyFile = file
                put(MediaStore.MediaColumns.DATA, file.absolutePath)
            }
        }

        val uri = resolver.insert(collection, values) ?: return false
        return try {
            val input = resolver.openInputStream(item.uri) ?: throw java.io.IOException("No input")
            input.use { source ->
                val output = resolver.openOutputStream(uri) ?: throw java.io.IOException("No output")
                output.use { source.copyTo(it) }
            }
            if (Build.VERSION.SDK_INT >= 29) {
                val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
                // Keep the original date so the copy sorts where the photo really belongs.
                runCatching {
                    val date = ContentValues().apply {
                        put(MediaStore.MediaColumns.DATE_MODIFIED, item.dateModified)
                    }
                    resolver.update(uri, date, null, null)
                }
            } else {
                legacyFile?.let {
                    android.media.MediaScannerConnection.scanFile(context, arrayOf(it.absolutePath), null, null)
                }
            }
            true
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            false
        }
    }

    // --- Trash / delete -------------------------------------------------------------------

    /** True when the user gave "All files access" (Android 11+), so no system pop-up is needed to delete. */
    fun hasFullAccess(): Boolean = Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()

    private fun includeTrashed() = android.os.Bundle().apply {
        if (Build.VERSION.SDK_INT >= 30) putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
    }

    /** Needs [hasFullAccess]. Moves items to the recycle bin (or back out of it) without any pop-up. Returns the count done. */
    suspend fun trashDirect(items: List<MediaItem>, trash: Boolean): Int = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 30) return@withContext 0
        val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_TRASHED, if (trash) 1 else 0) }
        items.count {
            try {
                resolver.update(it.uri, values, includeTrashed()) > 0
            } catch (e: Exception) {
                false
            }
        }
    }

    /** Needs [hasFullAccess]. Deletes items for good without any pop-up. Returns the count deleted. */
    suspend fun deleteDirect(items: List<MediaItem>): Int = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 30) return@withContext 0
        items.count {
            try {
                resolver.delete(it.uri, includeTrashed()) > 0
            } catch (e: Exception) {
                false
            }
        }
    }

    /** Android 11+: returns a system confirmation dialog to trash (or restore) the items. */
    fun trashRequest(items: List<MediaItem>, trash: Boolean): IntentSender? =
        if (Build.VERSION.SDK_INT >= 30) {
            MediaStore.createTrashRequest(resolver, items.map { it.uri }, trash).intentSender
        } else null

    /** Android 11+: returns a system confirmation dialog to delete the items permanently. */
    fun deleteRequest(items: List<MediaItem>): IntentSender? =
        if (Build.VERSION.SDK_INT >= 30) {
            MediaStore.createDeleteRequest(resolver, items.map { it.uri }).intentSender
        } else null

    // --- Rename ---------------------------------------------------------------------------

    /** Renames the file. Throws SecurityException if the app needs the user's permission first. */
    suspend fun rename(uri: Uri, newName: String) {
        withContext(Dispatchers.IO) {
            val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, newName) }
            val updated = resolver.update(uri, values, null, null)
            if (updated <= 0) throw java.io.IOException("Rename failed")
        }
    }

    /** A system dialog asking the user to allow changing these files, or null if not possible. */
    fun writeRequest(items: List<MediaItem>, cause: SecurityException): IntentSender? = when {
        Build.VERSION.SDK_INT >= 30 ->
            MediaStore.createWriteRequest(resolver, items.map { it.uri }).intentSender
        Build.VERSION.SDK_INT == 29 && cause is android.app.RecoverableSecurityException ->
            cause.userAction.actionIntent.intentSender
        else -> null
    }

    /** Android 8-10: delete directly (needs the legacy storage permission). Returns count deleted. */
    suspend fun deleteLegacy(items: List<MediaItem>): Int = withContext(Dispatchers.IO) {
        items.count {
            try {
                resolver.delete(it.uri, null, null) > 0
            } catch (e: Exception) {
                false
            }
        }
    }

    // --- Saving edits ---------------------------------------------------------------------

    /**
     * Saves [bitmap] as a new JPEG in Pictures/Ms Gallery (every edited, merged or generated picture goes there).
     * The name is "<stem> 1", "<stem> 2", ... (the first number not yet used in that folder), where the stem is
     * the [source] photo's name, or [baseName] when there is no source. Returns the new Uri and file name, or null.
     */
    @Suppress("DEPRECATION")
    suspend fun saveBitmap(bitmap: Bitmap, baseName: String, source: MediaItem? = null): Pair<Uri, String>? =
        withContext(Dispatchers.IO) {
            val relPath = "Pictures/Ms Gallery/"
            val legacyDir = if (Build.VERSION.SDK_INT < 29) File(Environment.getExternalStorageDirectory(), relPath) else null

            val stem = source?.name?.substringBeforeLast('.', source.name) ?: baseName
            var n = 1
            while (nameTaken("$stem $n.jpg", relPath, legacyDir)) n++
            val fileName = "$stem $n.jpg"

            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= 29) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, relPath)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                } else {
                    legacyDir!!.mkdirs()
                    put(MediaStore.Images.Media.DATA, File(legacyDir, fileName).absolutePath)
                }
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext null
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
                } ?: throw IllegalStateException("No output stream")
                if (Build.VERSION.SDK_INT >= 29) {
                    val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                    resolver.update(uri, done, null, null)
                }
                uri to fileName
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                null
            }
        }

    private fun nameTaken(
        name: String,
        relPath: String,
        legacyDir: File?,
        collection: Uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
    ): Boolean {
        if (Build.VERSION.SDK_INT >= 29) {
            val selection = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?"
            val args = arrayOf(name, relPath)
            val projection = arrayOf(MediaStore.MediaColumns._ID)
            val cursor = if (Build.VERSION.SDK_INT >= 30) {
                // Items in the recycle bin still hold their name, so count them too.
                val extras = android.os.Bundle().apply {
                    putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                    putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args)
                    putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
                }
                resolver.query(collection, projection, extras, null)
            } else {
                resolver.query(collection, projection, selection, args, null)
            }
            cursor?.use { return it.count > 0 }
            return false
        }
        return File(legacyDir, name).exists()
    }

    /** [name] if free in the folder, otherwise "stem 1.ext", "stem 2.ext", ... (first number not taken). */
    private fun uniqueName(name: String, relPath: String, legacyDir: File?, collection: Uri): String {
        if (!nameTaken(name, relPath, legacyDir, collection)) return name
        val ext = name.substringAfterLast('.', "")
        val stem = if (ext.isEmpty()) name else name.substringBeforeLast('.')
        var n = 1
        while (true) {
            val candidate = if (ext.isEmpty()) "$stem $n" else "$stem $n.$ext"
            if (!nameTaken(candidate, relPath, legacyDir, collection)) return candidate
            n++
        }
    }
}
