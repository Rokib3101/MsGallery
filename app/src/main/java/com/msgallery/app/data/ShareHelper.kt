package com.msgallery.app.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Sharing, with optional removal of GPS / camera metadata (EXIF) from the shared copy. */
object ShareHelper {

    private val STRIP_TAGS = listOf(
        ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_GPS_PROCESSING_METHOD,
        ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_SOFTWARE,
        ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL,
        ExifInterface.TAG_DATETIME_DIGITIZED,
    )

    private val STRIPPABLE = setOf("image/jpeg", "image/png", "image/webp")

    suspend fun share(context: Context, items: List<MediaItem>, stripExif: Boolean) {
        if (items.isEmpty()) return
        val intent = withContext(Dispatchers.IO) { buildIntent(context, items, stripExif) }
        context.startActivity(Intent.createChooser(intent, "Share"))
    }

    private fun buildIntent(context: Context, items: List<MediaItem>, strip: Boolean): Intent {
        val uris = items.map { prepare(context, it, strip) }
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = items[0].mimeType
                putExtra(Intent.EXTRA_STREAM, uris[0])
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            }
        }
        return intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** Returns the Uri to share: the original, or a metadata-free copy in the app cache. */
    private fun prepare(context: Context, item: MediaItem, strip: Boolean): Uri {
        if (!strip || item.isVideo || item.mimeType !in STRIPPABLE) return item.uri

        val ext = when (item.mimeType) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val out = File(dir, "${System.currentTimeMillis()}_${item.id}.$ext")

        return try {
            context.contentResolver.openInputStream(item.uri)?.use { input ->
                out.outputStream().use { input.copyTo(it) }
            } ?: return item.uri
            val exif = ExifInterface(out.absolutePath)
            STRIP_TAGS.forEach { exif.setAttribute(it, null) }
            exif.saveAttributes()
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", out)
        } catch (e: Exception) {
            reencode(context, item, out)
        }
    }

    /** Fallback: re-encode the pixels, which drops all metadata. */
    private fun reencode(context: Context, item: MediaItem, out: File): Uri {
        return try {
            val bmp = BitmapOps.decode(context, item.uri, 4096) ?: return item.uri
            out.outputStream().use {
                val format = if (item.mimeType == "image/png") Bitmap.CompressFormat.PNG
                else Bitmap.CompressFormat.JPEG
                bmp.compress(format, 95, it)
            }
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", out)
        } catch (e: Exception) {
            item.uri
        }
    }

    /** Removes temporary share copies older than an hour. */
    fun cleanup(context: Context) {
        val dir = File(context.cacheDir, "share")
        val cutoff = System.currentTimeMillis() - 60 * 60 * 1000
        dir.listFiles()?.forEach { if (it.lastModified() < cutoff) it.delete() }
    }
}
