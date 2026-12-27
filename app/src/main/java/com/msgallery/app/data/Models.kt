package com.msgallery.app.data

import android.net.Uri

/** One photo or video from MediaStore. Image and video ids can collide, so use [key] for identity. */
data class MediaItem(
    val id: Long,
    val uri: Uri,
    val name: String,
    val bucketId: Long,
    val bucketName: String,
    val isVideo: Boolean,
    val dateModified: Long, // seconds since epoch
    val size: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val mimeType: String,
    /** Folder path relative to storage root, e.g. "DCIM/Camera/" (empty if unknown). */
    val relativePath: String = "",
    /** When the photo was taken, in milliseconds (falls back to the modified time). */
    val dateTaken: Long = 0L,
    /** Absolute root of the storage volume holding the file, e.g. "/storage/emulated/0" or "/storage/1A2B-3C4D" (SD card). */
    val volumeRoot: String = "",
    /** MediaStore volume name, e.g. "external_primary" or the SD card's id. */
    val volumeName: String = "",
) {
    val key: String get() = uri.toString()
}

data class Album(
    val bucketId: Long,
    val name: String,
    val cover: MediaItem,
    val count: Int,
    val newestDate: Long = 0L,
    val oldestDate: Long = 0L,
)

/** Where Copy / Move should put files. [relativePath] is null for a brand-new folder. */
data class FolderTarget(
    val name: String,
    val relativePath: String?,
    /** Storage volume of the target folder (SD card or internal). Null = same volume as the file being copied. */
    val volumeRoot: String? = null,
    val volumeName: String? = null,
)

enum class SortOrder(val label: String, val groupsByDate: Boolean) {
    TAKEN_NEWEST("Date taken: new to old", true),
    TAKEN_OLDEST("Date taken: old to new", true),
    MODIFIED_NEWEST("Last modified: new to old", true),
    MODIFIED_OLDEST("Last modified: old to new", true),
    NAME("Name: A to Z", false),
    SIZE("Size: largest first", false),
}

enum class AlbumSortOrder(val label: String) {
    NEWEST("Time: new to old"),
    OLDEST("Time: old to new"),
    NAME("Name: A to Z"),
    COUNT("Most items first"),
}

enum class ThemeMode(val label: String) {
    SYSTEM("System default"),
    LIGHT("Light"),
    DARK("Dark"),
}

data class Settings(
    val columns: Int = 3,
    val sort: SortOrder = SortOrder.TAKEN_NEWEST,
    val albumSort: AlbumSortOrder = AlbumSortOrder.NEWEST,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val stripExifOnShare: Boolean = true,
    val showNames: Boolean = false,
    val appLock: Boolean = false,
    val hiddenAlbums: Set<Long> = emptySet(),
)

fun sortItems(list: List<MediaItem>, sort: SortOrder): List<MediaItem> = when (sort) {
    SortOrder.TAKEN_NEWEST -> list.sortedByDescending { it.dateTaken }
    SortOrder.TAKEN_OLDEST -> list.sortedBy { it.dateTaken }
    SortOrder.MODIFIED_NEWEST -> list.sortedByDescending { it.dateModified }
    SortOrder.MODIFIED_OLDEST -> list.sortedBy { it.dateModified }
    SortOrder.NAME -> list.sortedBy { it.name.lowercase() }
    SortOrder.SIZE -> list.sortedByDescending { it.size }
}
