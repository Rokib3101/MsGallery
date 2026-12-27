package com.msgallery.app.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/**
 * Shown once per app run (Android 11+) before the first move or delete that would otherwise end with
 * Android's own "Allow Ms Gallery to delete this photo?" pop-up. Granting "All files access" lets
 * moves and deletes happen directly, with no pop-up.
 */
@Composable
fun AllFilesAccessDialog(onAllow: () -> Unit, onSkip: () -> Unit) {
    AlertDialog(
        onDismissRequest = onSkip,
        title = { Text("Skip the confirmation pop-ups?") },
        text = {
            Text(
                "Android asks you to confirm each time Ms Gallery moves or deletes a photo that is in another " +
                    "folder. Allow \"All files access\" once and photos are moved straight into the folder you pick. " +
                    "Deleted items still go to the recycle bin."
            )
        },
        confirmButton = { TextButton(onClick = onAllow) { Text("Allow") } },
        dismissButton = { TextButton(onClick = onSkip) { Text("Not now") } },
    )
}

/** Opens the system page where the person can grant "All files access" to this app. */
fun openAllFilesAccessSettings(context: Context) {
    val intent = Intent(
        AndroidSettings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
        Uri.parse("package:${context.packageName}"),
    )
    try {
        context.startActivity(intent)
    } catch (e: Exception) {
        context.startActivity(Intent(AndroidSettings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
    }
}
