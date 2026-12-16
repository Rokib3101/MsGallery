package com.msgallery.app.ui.screens

import android.app.Activity
import android.provider.MediaStore
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.exifinterface.media.ExifInterface
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.msgallery.app.data.MediaItem
import com.msgallery.app.data.ShareHelper
import com.msgallery.app.ui.GalleryViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ViewerScreen(
    vm: GalleryViewModel,
    bucketId: Long,
    startIndex: Int,
    query: String,
    onBack: () -> Unit,
    onEdit: (Long) -> Unit,
) {
    val media by vm.visibleMedia.collectAsState()
    val settings by vm.settings.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Same list the grid showed: this folder, narrowed by the search text that was active.
    val items = remember(media, bucketId, query) {
        val folder = if (bucketId == -1L) media else media.filter { it.bucketId == bucketId }
        if (query.isBlank()) folder else folder.filter { it.name.contains(query, ignoreCase = true) }
    }

    if (items.isEmpty()) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    val pagerState = rememberPagerState(initialPage = startIndex.coerceIn(0, items.size - 1)) { items.size }
    var chromeVisible by remember { mutableStateOf(true) }
    var infoFor by remember { mutableStateOf<MediaItem?>(null) }
    var pendingDelete by remember { mutableStateOf<List<MediaItem>?>(null) }
    var moreOpen by remember { mutableStateOf(false) }
    var renameFor by remember { mutableStateOf<MediaItem?>(null) }
    var picker by remember { mutableStateOf<Boolean?>(null) } // null = closed, false = copy, true = move
    val albums by vm.albums.collectAsState()
    val current = items.getOrNull(pagerState.currentPage) ?: items.last()

    // The viewer is always dark, so make the status bar icons light while it is open.
    val view = LocalView.current
    DisposableEffect(Unit) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val previous = controller?.isAppearanceLightStatusBars
        controller?.isAppearanceLightStatusBars = false
        onDispose {
            if (controller != null && previous != null) {
                controller.isAppearanceLightStatusBars = previous
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            key = { index -> items.getOrNull(index)?.key ?: index },
        ) { page ->
            val item = items.getOrNull(page)
            if (item != null) {
                if (item.isVideo) {
                    VideoPage(item = item, active = pagerState.currentPage == page)
                } else {
                    ZoomableImage(item = item, onTap = { chromeVisible = !chromeVisible })
                }
            }
        }

        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xAA000000), Color.Transparent)))
                    .statusBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
                }
                Text(
                    current.name,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xAA000000))))
                    .navigationBarsPadding()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                if (!current.isVideo) {
                    IconButton(onClick = { onEdit(current.id) }) {
                        Icon(Icons.Outlined.Edit, "Edit", tint = Color.White)
                    }
                }
                IconButton(onClick = { picker = true }) {
                    Icon(Icons.AutoMirrored.Outlined.DriveFileMove, "Move to folder", tint = Color.White)
                }
                IconButton(onClick = {
                    if (needsOwnDeleteConfirm()) pendingDelete = listOf(current)
                    else vm.moveToTrash(listOf(current))
                }) { Icon(Icons.Outlined.Delete, "Delete", tint = Color.White) }

                Box {
                    IconButton(onClick = { moreOpen = true }) {
                        Icon(Icons.Filled.MoreVert, "More", tint = Color.White)
                    }
                    DropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Copy to folder…") },
                            onClick = { moreOpen = false; picker = false },
                        )
                        DropdownMenuItem(
                            text = { Text("Share") },
                            onClick = {
                                moreOpen = false
                                scope.launch { ShareHelper.share(context, listOf(current), settings.stripExifOnShare) }
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Details") },
                            onClick = { moreOpen = false; infoFor = current },
                        )
                        DropdownMenuItem(
                            text = { Text("Rename") },
                            onClick = { moreOpen = false; renameFor = current },
                        )
                    }
                }
            }
        }
    }

    infoFor?.let { InfoDialog(it) { infoFor = null } }
    renameFor?.let { item ->
        RenameDialog(
            item = item,
            onDismiss = { renameFor = null },
            onConfirm = { newBase -> vm.rename(item, newBase); renameFor = null },
        )
    }
    picker?.let { isMove ->
        FolderPickerDialog(
            title = if (isMove) "Move to…" else "Copy to…",
            albums = albums,
            onPick = { target ->
                vm.copyOrMove(listOf(current), target, move = isMove)
                picker = null
            },
            onDismiss = { picker = null },
        )
    }
    pendingDelete?.let { list ->
        DeleteConfirmDialog(
            count = list.size,
            onDismiss = { pendingDelete = null },
            onConfirm = { vm.moveToTrash(list); pendingDelete = null },
        )
    }
}

/** Pinch to zoom, drag to pan when zoomed, double-tap to toggle zoom. One finger at 1x lets the pager swipe. */
@Composable
private fun ZoomableImage(item: MediaItem, onTap: () -> Unit) {
    val context = LocalContext.current
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var box by remember { mutableStateOf(IntSize.Zero) }

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { box = it }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = {
                        scale = if (scale > 1f) 1f else 2.5f
                        offset = Offset.Zero
                    },
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.count { it.pressed }
                        if (pressed >= 2 || scale > 1.01f) {
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val newScale = (scale * zoom).coerceIn(1f, 6f)
                            val maxX = box.width * (newScale - 1f) / 2f
                            val maxY = box.height * (newScale - 1f) / 2f
                            offset = if (newScale <= 1.01f) {
                                Offset.Zero
                            } else {
                                Offset(
                                    (offset.x + pan.x).coerceIn(-maxX, maxX),
                                    (offset.y + pan.y).coerceIn(-maxY, maxY),
                                )
                            }
                            scale = newScale
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
    ) {
        AsyncImage(
            model = ImageRequest.Builder(context).data(item.uri).size(2048).build(),
            contentDescription = item.name,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        )
    }
}

/** Shows a thumbnail until the page is current, then creates a player (released when you swipe away). */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun VideoPage(item: MediaItem, active: Boolean) {
    val context = LocalContext.current
    if (!active) {
        AsyncImage(
            model = ImageRequest.Builder(context).data(item.uri).size(1080).build(),
            contentDescription = item.name,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
        return
    }

    val player = remember(item.uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(androidx.media3.common.MediaItem.fromUri(item.uri))
            prepare()
            playWhenReady = false
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }

    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                this.player = player
                useController = true
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun InfoDialog(item: MediaItem, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var location by remember(item.key) { mutableStateOf<String?>(null) }

    LaunchedEffect(item.key) {
        location = withContext(Dispatchers.IO) {
            if (item.isVideo) return@withContext null
            try {
                val uri = if (android.os.Build.VERSION.SDK_INT >= 29) {
                    MediaStore.setRequireOriginal(item.uri)
                } else item.uri
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    ExifInterface(stream).latLong?.let { String.format("%.5f, %.5f", it[0], it[1]) }
                }
            } catch (e: Exception) {
                null
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Details") },
        text = {
            Column {
                DetailRow("Name", item.name)
                DetailRow("Album", item.bucketName)
                DetailRow("Type", item.mimeType)
                if (item.width > 0) DetailRow("Size", "${item.width} × ${item.height}")
                DetailRow("File size", formatSize(item.size))
                if (item.isVideo) DetailRow("Duration", formatDuration(item.durationMs))
                DetailRow(
                    "Modified",
                    DateFormat.getDateTimeInstance().format(Date(item.dateModified * 1000))
                )
                location?.let { DetailRow("Location", it) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/** Edits the file name only; the extension (.jpg, .mp4 …) is kept and shown as a suffix. */
@Composable
fun RenameDialog(item: MediaItem, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    val ext = item.name.substringAfterLast('.', "")
    var text by remember(item.key) {
        mutableStateOf(if (ext.isEmpty()) item.name else item.name.substringBeforeLast('.'))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.filter { c -> c != '/' && c != '\\' } },
                singleLine = true,
                label = { Text("File name") },
                suffix = if (ext.isNotEmpty()) {
                    { Text(".$ext") }
                } else null,
            )
        },
        confirmButton = {
            TextButton(enabled = text.isNotBlank(), onClick = { onConfirm(text) }) { Text("Rename") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(label, style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
        Text(value, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
    }
}
