package com.msgallery.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.msgallery.app.data.MediaItem
import com.msgallery.app.data.ShareHelper
import com.msgallery.app.data.SortOrder
import com.msgallery.app.ui.GalleryViewModel
import kotlinx.coroutines.launch

/**
 * Photos of one folder ([bucketId] = -1 is the "All media" folder).
 * Has search by file name, date headers, the fast scrollbar, sorting, multi-select,
 * and share / copy / move / delete.
 *
 * [onOpen] receives the photo's position and the current search text, so the viewer can
 * show exactly the same list.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaGridScreen(
    vm: GalleryViewModel,
    bucketId: Long,
    onBack: () -> Unit,
    onOpen: (Int, String) -> Unit,
) {
    val media by vm.visibleMedia.collectAsState()
    val albums by vm.albums.collectAsState()
    val settings by vm.settings.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var query by rememberSaveable(bucketId) { mutableStateOf("") }
    val q = query.trim()

    val folderItems = remember(media, bucketId) {
        if (bucketId == -1L) media else media.filter { it.bucketId == bucketId }
    }
    val items = remember(folderItems, q) {
        if (q.isEmpty()) folderItems else folderItems.filter { it.name.contains(q, ignoreCase = true) }
    }
    val entries = remember(items, settings.sort) { buildEntries(items, settings.sort) }
    val folderName = if (bucketId == -1L) "All media" else folderItems.firstOrNull()?.bucketName ?: "folder"

    val gridState = rememberLazyGridState()
    var selected by remember { mutableStateOf(setOf<String>()) }
    var selectMenuOpen by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<List<MediaItem>?>(null) }
    var mergeDialog by remember { mutableStateOf(false) }
    var renameFor by remember { mutableStateOf<MediaItem?>(null) }
    var picker by remember { mutableStateOf<Boolean?>(null) } // null = closed, false = copy, true = move
    val selectionMode = selected.isNotEmpty()
    val selectedItems = items.filter { it.key in selected }

    BackHandler(enabled = selectionMode) { selected = emptySet() }

    Scaffold(
        topBar = {
            if (selectionMode) {
                TopAppBar(
                    title = { Text("${selected.size} selected") },
                    navigationIcon = {
                        IconButton(onClick = { selected = emptySet() }) {
                            Icon(Icons.Filled.Close, "Cancel selection")
                        }
                    },
                    actions = {
                        IconButton(onClick = { picker = true }) {
                            Icon(Icons.AutoMirrored.Outlined.DriveFileMove, "Move to folder")
                        }
                        IconButton(onClick = {
                            if (needsOwnDeleteConfirm()) pendingDelete = selectedItems
                            else { vm.moveToTrash(selectedItems); selected = emptySet() }
                        }) { Icon(Icons.Outlined.Delete, "Delete") }
                        Box {
                            IconButton(onClick = { selectMenuOpen = true }) {
                                Icon(Icons.Filled.MoreVert, "More")
                            }
                            DropdownMenu(
                                expanded = selectMenuOpen,
                                onDismissRequest = { selectMenuOpen = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Copy to folder…") },
                                    onClick = {
                                        selectMenuOpen = false
                                        picker = false
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Share") },
                                    onClick = {
                                        selectMenuOpen = false
                                        scope.launch {
                                            ShareHelper.share(context, selectedItems, settings.stripExifOnShare)
                                        }
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Rename") },
                                    enabled = selectedItems.size == 1,
                                    onClick = {
                                        selectMenuOpen = false
                                        renameFor = selectedItems.singleOrNull()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Merge photos…") },
                                    enabled = selectedItems.count { !it.isVideo } >= 2,
                                    onClick = {
                                        selectMenuOpen = false
                                        mergeDialog = true
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Select all") },
                                    onClick = {
                                        selected = items.map { it.key }.toSet()
                                        selectMenuOpen = false
                                    },
                                )
                            }
                        }
                    },
                )
            } else {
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
                        extra = { close ->
                            DropdownMenuItem(
                                text = { Text("Larger thumbnails") },
                                enabled = settings.columns > 2,
                                onClick = { vm.setColumns(settings.columns - 1); close() },
                            )
                            DropdownMenuItem(
                                text = { Text("Smaller thumbnails") },
                                enabled = settings.columns < 6,
                                onClick = { vm.setColumns(settings.columns + 1); close() },
                            )
                        },
                    )
                }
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
                    contentPadding = PaddingValues(2.dp),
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
                                val isSelected = item.key in selected
                                MediaThumb(
                                    item = item,
                                    selected = isSelected,
                                    selectionMode = selectionMode,
                                    onClick = {
                                        if (selectionMode) {
                                            selected = if (isSelected) selected - item.key else selected + item.key
                                        } else onOpen(entry.index, q)
                                    },
                                    onLongClick = { selected = selected + item.key },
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

    pendingDelete?.let { list ->
        DeleteConfirmDialog(
            count = list.size,
            onDismiss = { pendingDelete = null },
            onConfirm = { vm.moveToTrash(list); pendingDelete = null; selected = emptySet() },
        )
    }

    renameFor?.let { item ->
        RenameDialog(
            item = item,
            onDismiss = { renameFor = null },
            onConfirm = { newBase ->
                vm.rename(item, newBase)
                renameFor = null
                selected = emptySet()
            },
        )
    }

    if (mergeDialog) {
        val photos = selectedItems.filter { !it.isVideo }
        MergeDialog(
            photos = photos,
            onDismiss = { mergeDialog = false },
            onMerge = { ordered, layout, columns ->
                vm.mergePhotos(ordered, layout, columns)
                mergeDialog = false
                selected = emptySet()
            },
        )
    }

    picker?.let { isMove ->
        FolderPickerDialog(
            title = if (isMove) "Move to…" else "Copy to…",
            albums = albums,
            onPick = { target ->
                vm.copyOrMove(selectedItems, target, move = isMove)
                picker = null
                selected = emptySet()
            },
            onDismiss = { picker = null },
        )
    }
}
