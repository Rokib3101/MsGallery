package com.msgallery.app.ui.screens

import android.os.Build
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.RestoreFromTrash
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.msgallery.app.ui.GalleryViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(vm: GalleryViewModel, onBack: () -> Unit) {
    val trash by vm.trash.collectAsState()
    var selected by remember { mutableStateOf(setOf<String>()) }
    val selectionMode = selected.isNotEmpty()
    val selectedItems = trash.filter { it.key in selected }

    BackHandler(enabled = selectionMode) { selected = emptySet() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (selectionMode) "${selected.size} selected" else "Recycle bin") },
                navigationIcon = {
                    if (selectionMode) {
                        IconButton(onClick = { selected = emptySet() }) { Icon(Icons.Filled.Close, "Cancel") }
                    } else {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    }
                },
                actions = {
                    if (selectionMode) {
                        IconButton(onClick = { selected = trash.map { it.key }.toSet() }) {
                            Icon(Icons.Filled.SelectAll, "Select all")
                        }
                        IconButton(onClick = { vm.restore(selectedItems); selected = emptySet() }) {
                            Icon(Icons.Outlined.RestoreFromTrash, "Restore")
                        }
                        IconButton(onClick = { vm.deleteForever(selectedItems); selected = emptySet() }) {
                            Icon(Icons.Outlined.DeleteForever, "Delete permanently")
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (Build.VERSION.SDK_INT < 30) {
            Box(Modifier.fillMaxSize().padding(padding).padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    "The recycle bin needs Android 11 or newer. On this device deleted files are removed permanently.",
                    textAlign = TextAlign.Center,
                )
            }
        } else if (trash.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("The recycle bin is empty", style = MaterialTheme.typography.bodyLarge)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        "Items in the recycle bin are deleted automatically after about 30 days.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp),
                    )
                }
                items(trash, key = { it.key }) { item ->
                    val isSelected = item.key in selected
                    MediaThumb(
                        item = item,
                        selected = isSelected,
                        selectionMode = selectionMode,
                        onClick = {
                            selected = if (isSelected) selected - item.key else selected + item.key
                        },
                        onLongClick = { selected = selected + item.key },
                    )
                }
            }
        }
    }
}
