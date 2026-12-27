package com.msgallery.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.msgallery.app.data.MediaItem
import com.msgallery.app.data.MergeLayout

/**
 * Asks how to join the selected photos (row, column or grid) and lets the user set the order
 * by hand with the up/down arrows. The photos start in the order shown in the folder.
 */
@Composable
fun MergeDialog(photos: List<MediaItem>, onDismiss: () -> Unit, onMerge: (List<MediaItem>, MergeLayout, Int) -> Unit) {
    val count = photos.size
    var layout by remember { mutableStateOf(MergeLayout.HORIZONTAL) }
    var columns by remember { mutableIntStateOf(2) }
    val ordered = remember { mutableStateListOf<MediaItem>().apply { addAll(photos) } }
    val context = LocalContext.current

    fun move(from: Int, to: Int) {
        if (to !in ordered.indices) return
        val item = ordered.removeAt(from)
        ordered.add(to, item)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Merge $count photos") },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MergeLayout.values().forEach { l ->
                        FilterChip(selected = layout == l, onClick = { layout = l }, label = { Text(l.label) })
                    }
                }
                if (layout == MergeLayout.GRID) {
                    Text("Columns", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        (2..minOf(4, count)).forEach { n ->
                            FilterChip(selected = columns == n, onClick = { columns = n }, label = { Text("$n") })
                        }
                    }
                }
                Text(
                    "Order (first to last) — use the arrows to change it",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                )
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp)) {
                    itemsIndexed(ordered, key = { _, m -> m.id }) { index, item ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${index + 1}",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.size(24.dp),
                            )
                            Box(Modifier.size(48.dp).clip(RoundedCornerShape(6.dp))) {
                                AsyncImage(
                                    model = ImageRequest.Builder(context).data(item.uri).size(160).build(),
                                    contentDescription = item.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(48.dp),
                                )
                            }
                            Text(
                                item.name,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                            )
                            IconButton(onClick = { move(index, index - 1) }, enabled = index > 0) {
                                Icon(Icons.Filled.KeyboardArrowUp, "Move up")
                            }
                            IconButton(onClick = { move(index, index + 1) }, enabled = index < ordered.lastIndex) {
                                Icon(Icons.Filled.KeyboardArrowDown, "Move down")
                            }
                        }
                    }
                }
                Text(
                    "Photos are joined edge to edge with no border or gap. The result is saved as a new picture.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onMerge(ordered.toList(), layout, columns) }) { Text("Merge") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
