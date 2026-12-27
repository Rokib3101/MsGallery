package com.msgallery.app.ui

import android.app.Application
import android.content.IntentSender
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.msgallery.app.data.Album
import com.msgallery.app.data.AlbumSortOrder
import com.msgallery.app.data.FolderTarget
import com.msgallery.app.data.MediaItem
import com.msgallery.app.data.MediaRepository
import com.msgallery.app.data.MergeLayout
import com.msgallery.app.data.PhotoMerge
import com.msgallery.app.data.Settings
import com.msgallery.app.data.SettingsStore
import com.msgallery.app.data.SortOrder
import com.msgallery.app.data.ThemeMode
import com.msgallery.app.data.sortItems
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class GalleryViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = MediaRepository(app)
    private val store = SettingsStore(app)

    val settings: StateFlow<Settings> =
        store.settings.stateIn(viewModelScope, SharingStarted.Eagerly, Settings())

    /** True once saved settings have been read (avoids flashing the wrong theme / lock state). */
    val ready = MutableStateFlow(false)

    /** Set when another app (the camera, say) asks to see a picture; the UI opens it and clears this. */
    val viewRequest = MutableStateFlow<ViewRequest?>(null)
    fun requestView(uri: Uri?) { viewRequest.value = ViewRequest(uri) }
    val unlocked = MutableStateFlow(false)
    val showHidden = MutableStateFlow(false)
    val loading = MutableStateFlow(true)

    private val allMedia = MutableStateFlow<List<MediaItem>>(emptyList())
    val trash = MutableStateFlow<List<MediaItem>>(emptyList())

    /** System confirmation dialogs (trash / restore / delete) for the Activity to launch. */
    val intents = MutableSharedFlow<IntentSender>(extraBufferCapacity = 1)
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** Photos and videos to show, sorted, with hidden albums filtered out unless revealed. */
    val visibleMedia: StateFlow<List<MediaItem>> =
        combine(allMedia, settings, showHidden) { media, s, show ->
            val filtered = if (show) media else media.filter { it.bucketId !in s.hiddenAlbums }
            sortItems(filtered, s.sort)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val albums: StateFlow<List<Album>> = combine(visibleMedia, settings) { items, s ->
        val list = items.groupBy { it.bucketId }.map { (id, group) ->
            val newest = group.maxBy { it.dateTaken }
            Album(
                bucketId = id,
                name = newest.bucketName,
                cover = newest, // the newest photo is always the album cover
                count = group.size,
                newestDate = newest.dateTaken,
                oldestDate = group.minOf { it.dateTaken },
            )
        }
        when (s.albumSort) {
            AlbumSortOrder.NEWEST -> list.sortedByDescending { it.newestDate }
            AlbumSortOrder.OLDEST -> list.sortedBy { it.oldestDate }
            AlbumSortOrder.NAME -> list.sortedBy { it.name.lowercase() }
            AlbumSortOrder.COUNT -> list.sortedByDescending { it.count }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** True while a copy / move is running (shows a progress overlay). */
    val busy = MutableStateFlow(false)

    private var refreshJob: Job? = null
    private var stoppedAt = 0L

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            scheduleRefresh()
        }
    }

    init {
        val resolver = app.contentResolver
        resolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
        resolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer)
        viewModelScope.launch {
            store.settings.first()
            ready.value = true
        }
    }

    override fun onCleared() {
        getApplication<Application>().contentResolver.unregisterContentObserver(observer)
    }

    private fun scheduleRefresh() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            delay(400)
            refresh()
        }
    }

    fun refresh() {
        viewModelScope.launch {
            try {
                allMedia.value = repo.loadMedia()
                trash.value = repo.loadTrash()
            } catch (e: Exception) {
                // Usually a missing permission; the permission screen handles that.
            } finally {
                loading.value = false
            }
        }
    }

    // --- All files access prompt ---------------------------------------------------------

    /** Set when the first move / delete of this app run would need Android's confirmation pop-up. */
    val accessPrompt = MutableStateFlow<AccessPrompt?>(null)
    private var accessPromptShown = false
    private var afterSettings: (() -> Unit)? = null

    /**
     * Android 11+ shows a system pop-up for every delete unless the app has "All files access".
     * Once per app run we offer to grant it first; [resume] repeats the action afterwards.
     * Returns true when the offer was made, so the caller should stop and wait.
     */
    private fun offerFullAccessFirst(resume: () -> Unit): Boolean {
        if (Build.VERSION.SDK_INT < 30 || repo.hasFullAccess() || accessPromptShown) return false
        accessPromptShown = true
        accessPrompt.value = AccessPrompt(resume)
        return true
    }

    /** "Allow": the UI opens the system settings page; the action continues when the person comes back. */
    fun onAccessPromptAllow() {
        afterSettings = accessPrompt.value?.resume
        accessPrompt.value = null
    }

    /** "Not now": carry on with the usual system confirmation. */
    fun onAccessPromptSkip() {
        val resume = accessPrompt.value?.resume
        accessPrompt.value = null
        resume?.invoke()
    }

    /** Called whenever the app comes to the front; continues the action that was waiting for the settings page. */
    fun onReturnedFromSettings() {
        val resume = afterSettings ?: return
        afterSettings = null
        resume()
    }

    // --- Delete / trash -------------------------------------------------------------------

    fun moveToTrash(items: List<MediaItem>) {
        if (items.isEmpty()) return
        if (offerFullAccessFirst { moveToTrash(items) }) return
        if (repo.hasFullAccess()) {
            viewModelScope.launch {
                val n = repo.trashDirect(items, true)
                messages.tryEmit(if (n > 0) "Moved $n item(s) to the recycle bin" else "Could not delete")
                refresh()
            }
        } else if (Build.VERSION.SDK_INT >= 30) {
            repo.trashRequest(items, true)?.let { intents.tryEmit(it) }
        } else {
            deletePermanentlyLegacy(items)
        }
    }

    fun restore(items: List<MediaItem>) {
        if (items.isEmpty()) return
        if (repo.hasFullAccess()) {
            viewModelScope.launch {
                val n = repo.trashDirect(items, false)
                messages.tryEmit(if (n > 0) "Restored $n item(s)" else "Could not restore")
                refresh()
            }
        } else {
            repo.trashRequest(items, false)?.let { intents.tryEmit(it) }
        }
    }

    fun deleteForever(items: List<MediaItem>) {
        if (items.isEmpty()) return
        if (offerFullAccessFirst { deleteForever(items) }) return
        if (repo.hasFullAccess()) {
            viewModelScope.launch {
                val n = repo.deleteDirect(items)
                messages.tryEmit("Deleted $n item(s)")
                refresh()
            }
        } else if (Build.VERSION.SDK_INT >= 30) {
            repo.deleteRequest(items)?.let { intents.tryEmit(it) }
        } else {
            deletePermanentlyLegacy(items)
        }
    }

    private fun deletePermanentlyLegacy(items: List<MediaItem>) {
        viewModelScope.launch {
            val n = repo.deleteLegacy(items)
            messages.tryEmit(if (n == items.size) "Deleted $n item(s)" else "Deleted $n of ${items.size} item(s)")
            refresh()
        }
    }

    // --- Copy / move ----------------------------------------------------------------------

    /**
     * Copies [items] into [target]. With [move] the originals are removed afterwards
     * (Android 11+ shows one system confirmation for deleting the originals).
     */
    fun copyOrMove(items: List<MediaItem>, target: FolderTarget, move: Boolean) {
        if (items.isEmpty()) return
        if (move && offerFullAccessFirst { copyOrMove(items, target, move) }) return
        viewModelScope.launch {
            // Moving a photo into the folder it is already in would do nothing.
            val todo = if (move) {
                items.filter {
                    repo.destinationPath(it, target) != it.relativePath ||
                        repo.destinationRoot(it, target) != it.volumeRoot
                }
            } else items
            if (todo.isEmpty()) {
                messages.tryEmit("Already in \"${target.name}\"")
                return@launch
            }

            busy.value = true
            val copied = try {
                repo.copyTo(todo, target)
            } finally {
                busy.value = false
            }
            refresh()

            if (copied.isEmpty()) {
                messages.tryEmit("Could not ${if (move) "move" else "copy"} to \"${target.name}\"")
                return@launch
            }
            // Without "All files access" Android may force the copy into Pictures/<name>; say so instead of surprising the person.
            val wanted = target.relativePath?.takeIf { it.isNotEmpty() }?.let { it.trimEnd('/') + "/" }
            val landed = repo.destinationPath(copied.first(), target)
            if (wanted != null && landed != wanted) {
                messages.tryEmit("Android only allows photos in Pictures or DCIM without \"All files access\". Saved in \"$landed\" instead.")
            }
            val partial = if (copied.size < todo.size) " (${todo.size - copied.size} failed)" else ""
            if (!move) {
                messages.tryEmit("Copied ${copied.size} item(s) to \"${target.name}\"$partial")
            } else if (repo.hasFullAccess()) {
                val removed = repo.deleteDirect(copied)
                messages.tryEmit("Moved $removed item(s) to \"${target.name}\"$partial")
                refresh()
            } else if (Build.VERSION.SDK_INT >= 30) {
                // Without "All files access" Android itself asks the person to confirm removing the originals.
                repo.deleteRequest(copied)?.let { intents.tryEmit(it) }
            } else {
                val removed = repo.deleteLegacy(copied)
                messages.tryEmit("Moved $removed item(s) to \"${target.name}\"$partial")
                refresh()
            }
        }
    }

    // --- Rename ---------------------------------------------------------------------------

    private var pendingRename: Pair<MediaItem, String>? = null

    /** Renames [item] to [baseName], keeping its file extension. */
    fun rename(item: MediaItem, baseName: String) {
        val clean = baseName.trim()
        if (clean.isEmpty() || clean.any { it == '/' || it == '\\' }) {
            messages.tryEmit("Please enter a valid name")
            return
        }
        val ext = item.name.substringAfterLast('.', "")
        val newName = if (ext.isEmpty()) clean else "$clean.$ext"
        if (newName == item.name) return
        viewModelScope.launch { performRename(item, newName, allowPrompt = true) }
    }

    private suspend fun performRename(item: MediaItem, newName: String, allowPrompt: Boolean) {
        try {
            repo.rename(item.uri, newName)
            messages.tryEmit("Renamed to \"$newName\"")
            refresh()
        } catch (e: SecurityException) {
            // Files from other apps need the user's OK first (system dialog), then we retry once.
            val sender = if (allowPrompt) repo.writeRequest(listOf(item), e) else null
            if (sender != null) {
                pendingRename = item to newName
                intents.tryEmit(sender)
            } else {
                messages.tryEmit("Not allowed to rename this file")
            }
        } catch (e: Exception) {
            messages.tryEmit("Could not rename (is the name already used?)")
        }
    }

    /** Called when a system confirmation dialog (trash, delete, write access) closes. */
    fun onSystemDialogResult(ok: Boolean) {
        val pending = pendingRename
        pendingRename = null
        if (ok && pending != null) {
            viewModelScope.launch { performRename(pending.first, pending.second, allowPrompt = false) }
        } else {
            refresh()
        }
    }

    // --- Saving ---------------------------------------------------------------------------

    /** The photo with this MediaStore id, if it is in the library. */
    fun findPhoto(id: Long): MediaItem? = allMedia.value.firstOrNull { it.id == id && !it.isVideo }

    /** Saves [bitmap] as a new picture in Pictures/Ms Gallery (named after [source] when given). Returns its file name, or null on failure. */
    suspend fun saveEdited(bitmap: android.graphics.Bitmap, baseName: String, source: MediaItem? = null): String? {
        val saved = repo.saveBitmap(bitmap, baseName, source)
        refresh()
        return saved?.second
    }

    /** Joins [items] (photos only) into one picture, with no border or gap, and saves it as a new file. */
    fun mergePhotos(items: List<MediaItem>, layout: MergeLayout, columns: Int) {
        val photos = items.filter { !it.isVideo }
        if (photos.size < 2) {
            messages.tryEmit("Select at least 2 photos to merge")
            return
        }
        viewModelScope.launch {
            busy.value = true
            try {
                val merged = withContext(Dispatchers.IO) {
                    try {
                        PhotoMerge.merge(getApplication(), photos.map { it.uri }, layout, columns)
                    } catch (e: Exception) {
                        null
                    } catch (e: OutOfMemoryError) {
                        null
                    }
                }
                if (merged == null) {
                    messages.tryEmit("Could not merge these photos")
                } else {
                    val ok = saveEdited(merged, "Merged", photos.first()) != null
                    messages.tryEmit(if (ok) "Merged photo saved to Pictures/Ms Gallery" else "Could not save the merged photo")
                }
            } finally {
                busy.value = false
            }
        }
    }

    // --- Settings -------------------------------------------------------------------------

    fun setColumns(v: Int) { viewModelScope.launch { store.setColumns(v) } }
    fun setSort(v: SortOrder) { viewModelScope.launch { store.setSort(v) } }
    fun setAlbumSort(v: AlbumSortOrder) { viewModelScope.launch { store.setAlbumSort(v) } }
    fun setTheme(v: ThemeMode) { viewModelScope.launch { store.setTheme(v) } }
    fun setDynamicColor(v: Boolean) { viewModelScope.launch { store.setDynamicColor(v) } }
    fun setStripExif(v: Boolean) { viewModelScope.launch { store.setStripExif(v) } }
    fun setShowNames(v: Boolean) { viewModelScope.launch { store.setShowNames(v) } }
    fun setAppLock(v: Boolean) { viewModelScope.launch { store.setAppLock(v) } }

    fun toggleHidden(bucketId: Long) {
        viewModelScope.launch {
            val current = settings.value.hiddenAlbums
            store.setHidden(if (bucketId in current) current - bucketId else current + bucketId)
        }
    }

    // --- App lock -------------------------------------------------------------------------

    fun onBackgrounded() {
        stoppedAt = SystemClock.elapsedRealtime()
    }

    /** Re-locks if the app was in the background for more than 30 seconds. */
    fun onForegrounded() {
        if (settings.value.appLock && stoppedAt > 0 &&
            SystemClock.elapsedRealtime() - stoppedAt > 30_000
        ) {
            unlocked.value = false
            showHidden.value = false
        }
    }
}

/** A move or delete waiting for the person to decide about "All files access"; [resume] repeats it afterwards. */
class AccessPrompt(val resume: () -> Unit)

/** [uri] is the picture to show, or null for "just open the newest photo". [stamp] makes every request distinct. */
data class ViewRequest(val uri: Uri?, val stamp: Long = SystemClock.elapsedRealtime())
