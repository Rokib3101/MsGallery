package com.msgallery.app.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.videoFrameMillis
import com.msgallery.app.data.Album
import com.msgallery.app.data.AlbumSortOrder
import com.msgallery.app.data.MediaItem
import com.msgallery.app.ui.BiometricHelper
import com.msgallery.app.ui.GalleryViewModel

/**
 * Home screen: one card per folder (plus "All media"). The search bar filters folders by name.
 * Sorting here orders the folders themselves.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumsScreen(
    vm: GalleryViewModel,
    activity: FragmentActivity,
    onOpenAlbum: (Long) -> Unit,
    onTrash: () -> Unit,
    onSettings: () -> Unit,
) {
    val albums by vm.albums.collectAsState()
    val media by vm.visibleMedia.collectAsState()
    val settings by vm.settings.collectAsState()
    val showHidden by vm.showHidden.collectAsState()
    val loading by vm.loading.collectAsState()

    var query by rememberSaveable { mutableStateOf("") }
    var menuOpen by remember { mutableStateOf(false) }
    var optionsFor by remember { mutableStateOf<Album?>(null) }

    val q = query.trim()
    val shownAlbums = remember(albums, q) {
        if (q.isEmpty()) albums else albums.filter { it.name.contains(q, ignoreCase = true) }
    }
    val showAllMedia = media.isNotEmpty() && (q.isEmpty() || "all media".contains(q, ignoreCase = true))

    Scaffold(
        topBar = {
            SearchTopBar(
                query = query,
                onQuery = { query = it },
                placeholder = "Search folders",
                onBack = null,
            ) {
                SortMenuButton(
                    options = AlbumSortOrder.values().toList(),
                    selected = settings.albumSort,
                    label = { it.label },
                    onSelect = { vm.setAlbumSort(it) },
                )
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "More")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Recycle bin") },
                            onClick = { menuOpen = false; onTrash() },
                        )
                        DropdownMenuItem(
                            text = { Text(if (showHidden) "Hide hidden albums" else "Show hidden albums") },
                            onClick = {
                                menuOpen = false
                                if (showHidden) {
                                    vm.showHidden.value = false
                                } else if (BiometricHelper.canAuthenticate(activity)) {
                                    BiometricHelper.authenticate(activity, "Show hidden albums") {
                                        vm.showHidden.value = true
                                    }
                                } else {
                                    vm.showHidden.value = true
                                }
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(if (settings.showNames) "Hide file names" else "Show file names") },
                            onClick = { menuOpen = false; vm.setShowNames(!settings.showNames) },
                        )
                        DropdownMenuItem(
                            text = { Text("Settings") },
                            onClick = { menuOpen = false; onSettings() },
                        )
                    }
                }
            }
        },
    ) { padding ->
        if (media.isEmpty() && !loading) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("No photos or videos found", style = MaterialTheme.typography.bodyLarge)
            }
        } else if (!showAllMedia && shownAlbums.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("No folders named \"$q\"", style = MaterialTheme.typography.bodyLarge)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (showAllMedia) {
                    item {
                        AlbumCard(
                            name = "All media",
                            count = media.size,
                            cover = media.first(),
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
                        hidden = album.bucketId in settings.hiddenAlbums,
                        onClick = { onOpenAlbum(album.bucketId) },
                        onLongClick = { optionsFor = album },
                    )
                }
            }
        }
    }

    optionsFor?.let { album ->
        val isHidden = album.bucketId in settings.hiddenAlbums
        AlertDialog(
            onDismissRequest = { optionsFor = null },
            title = { Text(album.name) },
            text = {
                Text(
                    if (isHidden) "This album is hidden from the main view."
                    else "Hidden albums disappear from the gallery until you reveal them from the menu."
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.toggleHidden(album.bucketId); optionsFor = null }) {
                    Text(if (isHidden) "Unhide album" else "Hide album")
                }
            },
            dismissButton = { TextButton(onClick = { optionsFor = null }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AlbumCard(
    name: String,
    count: Int,
    cover: MediaItem,
    hidden: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val context = LocalContext.current
    Column(Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(cover.uri)
                    .size(500)
                    .videoFrameMillis(1000)
                    .build(),
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (hidden) {
                Icon(
                    Icons.Filled.VisibilityOff, "Hidden",
                    tint = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .background(Color(0x99000000), RoundedCornerShape(50))
                        .padding(4.dp),
                )
            }
        }
        Text(
            name,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
        Text(
            "$count items",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
