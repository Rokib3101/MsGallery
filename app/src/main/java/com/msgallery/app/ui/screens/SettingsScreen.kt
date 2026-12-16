package com.msgallery.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.fragment.app.FragmentActivity
import com.msgallery.app.data.SortOrder
import com.msgallery.app.data.ThemeMode
import com.msgallery.app.ui.BiometricHelper
import com.msgallery.app.ui.GalleryViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: GalleryViewModel, activity: FragmentActivity, onBack: () -> Unit) {
    val s by vm.settings.collectAsState()
    var columnsDraft by remember(s.columns) { mutableFloatStateOf(s.columns.toFloat()) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
        ) {
            SectionTitle("Appearance")
            ThemeMode.values().forEach { mode ->
                RadioRow(mode.label, s.theme == mode) { vm.setTheme(mode) }
            }
            if (Build.VERSION.SDK_INT >= 31) {
                SwitchRow(
                    "Dynamic colours",
                    "Use colours from your wallpaper",
                    s.dynamicColor,
                ) { vm.setDynamicColor(it) }
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionTitle("Grid")
            Text(
                "Columns: ${columnsDraft.roundToInt()}",
                modifier = Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.bodyLarge,
            )
            Slider(
                value = columnsDraft,
                onValueChange = { columnsDraft = it },
                onValueChangeFinished = { vm.setColumns(columnsDraft.roundToInt()) },
                valueRange = 2f..6f,
                steps = 3,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Text(
                "Sort by",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodyLarge,
            )
            SortOrder.values().forEach { order ->
                RadioRow(order.label, s.sort == order) { vm.setSort(order) }
            }

            if (Build.VERSION.SDK_INT >= 30) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SectionTitle("Deleting")
                val context = LocalContext.current
                var fullAccess by remember { mutableStateOf(Environment.isExternalStorageManager()) }
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { fullAccess = Environment.isExternalStorageManager() }
                SwitchRow(
                    "Delete without asking",
                    "Android shows an \"Allow Ms Gallery to move this photo to trash?\" pop-up each time. " +
                        "Turn this on and allow \"All files access\" to skip it; deleted items still go to the recycle bin.",
                    fullAccess,
                ) {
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
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionTitle("Privacy")
            SwitchRow(
                "Remove location when sharing",
                "Strips GPS, camera model and time stamps from the copy you share",
                s.stripExifOnShare,
            ) { vm.setStripExif(it) }
            SwitchRow(
                "App lock",
                "Ask for fingerprint, face or screen lock when opening. Locks after 30 s in the background.",
                s.appLock,
            ) { wantOn ->
                if (!BiometricHelper.canAuthenticate(activity)) {
                    vm.messages.tryEmit("Set up a screen lock or biometrics on your device first")
                } else {
                    BiometricHelper.authenticate(
                        activity,
                        if (wantOn) "Turn on app lock" else "Turn off app lock",
                    ) { vm.setAppLock(wantOn) }
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionTitle("About")
            Text(
                "Ms Gallery 1.0.0\nNo ads, no tracking, no internet permission.",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
