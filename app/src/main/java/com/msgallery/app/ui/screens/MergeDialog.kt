package com.msgallery.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.msgallery.app.data.MergeLayout

/** Asks how to join the selected photos: in a row, in a column, or in a grid. */
@Composable
fun MergeDialog(count: Int, onDismiss: () -> Unit, onMerge: (MergeLayout, Int) -> Unit) {
    var layout by remember { mutableStateOf(MergeLayout.HORIZONTAL) }
    var columns by remember { mutableIntStateOf(2) }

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
                    "Photos are joined edge to edge with no border or gap, in the order shown in the folder. " +
                        "The result is saved as a new picture.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onMerge(layout, columns) }) { Text("Merge") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
