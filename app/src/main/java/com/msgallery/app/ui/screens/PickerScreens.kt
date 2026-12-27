package com.msgallery.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.msgallery.app.data.Album
import com.msgallery.app.data.AlbumSortOrder
import com.msgallery.app.data.MediaItem
import com.msgallery.app.data.SortOrder
import com.msgallery.app.ui.GalleryViewModel

/**
 * What another app asked for when it opened Ms Gallery as a picker (a browser upload, say).
 * [mimeTypes] are the accepted types (all images, all videos, or one exact type such as image/png);
 * an empty list or a match-everything type means anything.
 */
data class PickRequest(val multiple: Boolean, val mimeTypes: List<String>) {

    fun accepts(item: MediaItem): Boolean {
        if (mimeTypes.isEmpty()) return true
        return mimeTypes.any { type ->
            when (type) {
                "*/*", "*" -> true
                "image/*" -> !item.isVideo
                "video/*" -> item.isVideo
                else -> item.mimeType.equals(type, ignoreCase = true)
            }
        }
    }
}

/** Groups [items] into folders, newest photo as the cover, ordered by [sort]. */
private fun buildAlbums(items: List<MediaItem>, sort: AlbumSortOrder): List<Album> {
    val list = items.groupBy { it.bucketId }.map { (id, group) ->
        val newest = group.maxBy { it.dateTaken }
        Album(
            bucketId = id,
            name = newest.bucketName,
            cover = newest,
            count = group.size,
            newestDate = newest.dateTaken,
            oldestDate = group.minOf { it.dateTaken },
        )
    }
    return when (sort) {
        AlbumSortOrder.NEWEST -> list.sortedByDescending { it.newestDate }
        AlbumSortOrder.OLDEST -> list.sortedBy { it.oldestDate }
        AlbumSortOrder.NAME -> list.sortedBy { it.name.lowercase() }
        AlbumSortOrder.COUNT -> list.sortedByDescending { it.count }
    }
}

/**
 * The picker's navigation: folder cards with cover photos (searchable by folder name), and inside a
 * folder the photos (searchable by file name). Tapping a photo returns it at once, or, when the other
 * app allows several, ticks it and a "Done" button returns them all.
 */
@Composable
fun PickerNav(
    vm: GalleryViewModel,
    request: PickRequest,
    onPicked: (List<MediaItem>) -> Unit,
    onCancel: () -> Unit,
) {
    val nav = rememberNavController()
    val selected = remember { mutableStateListOf<MediaItem>() }

    Box(Modifier.fillMaxSize()) {
        NavHost(navController = nav, startDestination = "albums") {
            composable("albums") {
                PickerAlbumsScreen(
                    vm = vm,
                    request = request,
                    onOpenAlbum = { nav.navigate("album/$it") },
                    onCancel = onCancel,
                )
            }
            composable(
                route = "album/{bucketId}",
                arguments = listOf(navArgument("bucketId") { type = NavType.LongType }),
            ) { entry ->
                PickerGridScreen(
                    vm = vm,
                    request = request,
                    bucketId = entry.arguments?.getLong("bucketId") ?: -1L,
                    selected = selected,
                    onBack = { nav.popBackStack() },
                    onPicked = onPicked,
                )
            }
        }
        if (request.multiple && selected.isNotEmpty()) {
            ExtendedFloatingActionButton(
                onClick = { onPicked(selected.toList()) },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(16.dp),
            ) {
                Icon(Icons.Filled.Check, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Done (${selected.size})")
            }
        }
    }
}

@Composable
private fun PickerAlbumsScreen(
    vm: GalleryViewModel,
    request: PickRequest,
    onOpenAlbum: (Long) -> Unit,
    onCancel: () -> Unit,
) {
    val media by vm.visibleMedia.collectAsState()
    val settings by vm.settings.collectAsState()
    val loading by vm.loading.collectAsState()

    var query by rememberSaveable { mutableStateOf("") }
    val q = query.trim()

    val accepted = remember(media, request) { media.filter { request.accepts(it) } }
    val albums = remember(accepted, settings.albumSort) { buildAlbums(accepted, settings.albumSort) }
    val shownAlbums = remember(albums, q) {
        if (q.isEmpty()) albums else albums.filter { it.name.contains(q, ignoreCase = true) }
    }
    val showAllMedia = accepted.isNotEmpty() && (q.isEmpty() || "all media".contains(q, ignoreCase = true))

    Scaffold(
        topBar = {
            SearchTopBar(
                query = query,
                onQuery = { query = it },
                placeholder = "Search folders",
                onBack = onCancel,
            ) {
                SortMenuButton(
                    options = AlbumSortOrder.values().toList(),
                    selected = settings.albumSort,
                    label = { it.label },
                    onSelect = { vm.setAlbumSort(it) },
                )
            }
        },
    ) { padding ->
        if (accepted.isEmpty() && !loading) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("No matching photos or videos found", style = MaterialTheme.typography.bodyLarge)
            }
        } else if (!showAllMedia && shownAlbums.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("No folders named \"$q\"", style = MaterialTheme.typography.bodyLarge)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 96.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (showAllMedia) {
                    item {
                        AlbumCard(
                            name = "All media",
                            count = accepted.size,
                            cover = accepted.maxBy { it.dateTaken },
                            hidden = false,
                            onClick = { onOpenAlbum(-1L) },
                            onLongClick = {},
                        )
                    }
                }
                items(shownAlbums, key = { it.bucketId }) { album ->
                    AlbumCard(
                        name = album.name,
                        count = album.count,
                        cover = album.cover,
                        hidden = false,
                        onClick = { onOpenAlbum(album.bucketId) },
                        onLongClick = {},
                    )
                }
            }
        }
    }
}

@Composable
private fun PickerGridScreen(
    vm: GalleryViewModel,
    request: PickRequest,
    bucketId: Long,
    selected: MutableList<MediaItem>,
    onBack: () -> Unit,
    onPicked: (List<MediaItem>) -> Unit,
) {
    val media by vm.visibleMedia.collectAsState()
    val settings by vm.settings.collectAsState()

    var query by rememberSaveable(bucketId) { mutableStateOf("") }
    val q = query.trim()

    val folderItems = remember(media, bucketId, request) {
        media.filter { request.accepts(it) && (bucketId == -1L || it.bucketId == bucketId) }
    }
    val items = remember(folderItems, q) {
        if (q.isEmpty()) folderItems else folderItems.filter { it.name.contains(q, ignoreCase = true) }
    }
    val entries = remember(items, settings.sort) { buildEntries(items, settings.sort) }
    val folderName = if (bucketId == -1L) "All media" else folderItems.firstOrNull()?.bucketName ?: "folder"
    val gridState = rememberLazyGridState()

    fun toggle(item: MediaItem) {
        if (selected.any { it.key == item.key }) selected.removeAll { it.key == item.key }
        else selected.add(item)
    }

    Scaffold(
        topBar = {
            SearchTopBar(
                query = query,
                onQuery = { query = it },
                placeholder = "Search in $folderName",
                onBack = onBack,
            ) {
                SortMenuButton(
                    options = SortOrder.values().toList(),
                    selected = settings.sort,
                    label = { it.label },
                    onSelect = { vm.setSort(it) },
                )
            }
        },
    ) { padding ->
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(
                    if (q.isNotEmpty()) "No photos named \"$q\"" else "Nothing here",
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        } else {
            Box(Modifier.fillMaxSize().padding(padding)) {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(settings.columns),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 2.dp, top = 2.dp, end = 2.dp, bottom = 96.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(
                        entries,
                        key = { it.key },
                        span = { entry ->
                            if (entry is HeaderEntry) GridItemSpan(maxLineSpan) else GridItemSpan(1)
                        },
                        contentType = { if (it is HeaderEntry) 0 else 1 },
                    ) { entry ->
                        when (entry) {
                            is HeaderEntry -> Text(
                                entry.label,
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
                            )
                            is PhotoEntry -> {
                                val item = entry.item
                                MediaThumb(
                                    item = item,
                                    selected = selected.any { it.key == item.key },
                                    selectionMode = request.multiple,
                                    onClick = {
                                        if (request.multiple) toggle(item) else onPicked(listOf(item))
                                    },
                                    onLongClick = { if (request.multiple) toggle(item) },
                                    showName = settings.showNames,
                                )
                            }
                        }
                    }
                }
                FastScrollbar(
                    state = gridState,
                    entryCount = entries.size,
                    labelAt = { index -> labelAt(entries, index) },
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
            }
        }
    }
}
