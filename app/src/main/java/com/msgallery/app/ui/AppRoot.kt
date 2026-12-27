package com.msgallery.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import android.widget.Toast
import com.msgallery.app.data.MediaItem
import kotlinx.coroutines.delay
import com.msgallery.app.ui.screens.AlbumsScreen
import com.msgallery.app.ui.screens.AllFilesAccessDialog
import com.msgallery.app.ui.screens.openAllFilesAccessSettings
import com.msgallery.app.ui.screens.EditorScreen
import com.msgallery.app.ui.screens.LockScreen
import com.msgallery.app.ui.screens.MediaGridScreen
import com.msgallery.app.ui.screens.PermissionScreen
import com.msgallery.app.ui.screens.PickRequest
import com.msgallery.app.ui.screens.PickerNav
import com.msgallery.app.ui.screens.SettingsScreen
import com.msgallery.app.ui.screens.TrashScreen
import com.msgallery.app.ui.screens.ViewerScreen

/** Permissions needed to list photos and videos. */
private fun requiredPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= 33) {
        arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
    } else {
        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

/** Everything we ask for in one prompt (location access and legacy write access are optional). */
private fun requestedPermissions(): Array<String> {
    val list = requiredPermissions().toMutableList()
    if (Build.VERSION.SDK_INT >= 29) list += Manifest.permission.ACCESS_MEDIA_LOCATION
    if (Build.VERSION.SDK_INT <= 28) list += Manifest.permission.WRITE_EXTERNAL_STORAGE
    return list.toTypedArray()
}

/**
 * [pick] is set when another app opened Ms Gallery as a picker: the same lock and permission
 * screens apply, then the picker screens replace the normal gallery.
 */
@Composable
fun AppRoot(
    vm: GalleryViewModel,
    activity: FragmentActivity,
    pick: PickRequest? = null,
    onPicked: (List<MediaItem>) -> Unit = {},
    onCancelPick: () -> Unit = {},
) {
    val ready by vm.ready.collectAsState()
    val settings by vm.settings.collectAsState()
    val unlocked by vm.unlocked.collectAsState()
    val context = LocalContext.current

    if (!ready) {
        Box(Modifier.fillMaxSize())
        return
    }

    if (settings.appLock && !unlocked) {
        LockScreen(
            activity = activity,
            onUnlocked = { vm.unlocked.value = true },
            onUnavailable = {
                // The device lock was removed; turn the app lock off instead of locking the user out.
                vm.setAppLock(false)
                vm.unlocked.value = true
            },
        )
        return
    }

    fun hasAccess() = requiredPermissions().all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    var granted by remember { mutableStateOf(hasAccess()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = hasAccess() }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted = hasAccess() }

    LaunchedEffect(granted) { if (granted) vm.refresh() }

    if (!granted) {
        PermissionScreen(
            onRequest = { launcher.launch(requestedPermissions()) },
            onOpenSettings = {
                context.startActivity(
                    Intent(
                        AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null)
                    )
                )
            },
        )
        return
    }

    if (pick != null) {
        PickerNav(vm = vm, request = pick, onPicked = onPicked, onCancel = onCancelPick)
        return
    }

    val accessPrompt by vm.accessPrompt.collectAsState()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.onReturnedFromSettings() }
    if (accessPrompt != null) {
        AllFilesAccessDialog(
            onAllow = {
                vm.onAccessPromptAllow()
                openAllFilesAccessSettings(context)
            },
            onSkip = { vm.onAccessPromptSkip() },
        )
    }

    val busy by vm.busy.collectAsState()
    Box(Modifier.fillMaxSize()) {
        AppNav(vm, activity)
        if (busy) {
            // Blocks taps while files are being copied.
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0x66000000))
                    .clickable(enabled = true, indication = null, interactionSource = remember { MutableInteractionSource() }) {},
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }
        }
    }
}

@Composable
private fun AppNav(vm: GalleryViewModel, activity: FragmentActivity) {
    val nav = rememberNavController()
    val request by vm.viewRequest.collectAsState()

    // Another app (e.g. the camera's thumbnail) asked to see a picture: open it in the viewer.
    LaunchedEffect(request) {
        val r = request ?: return@LaunchedEffect
        if (r.uri == null) delay(600) // let the refreshed list arrive
        var target = -1
        for (attempt in 0 until 8) {
            val list = vm.visibleMedia.value
            if (list.isNotEmpty()) {
                target = indexOfRequested(list, r.uri)
                if (target >= 0 || r.uri == null) break
            }
            delay(300) // a just-captured photo can take a moment to show up
        }
        vm.viewRequest.value = null
        val list = vm.visibleMedia.value
        if (list.isEmpty()) return@LaunchedEffect
        if (target < 0) {
            val newest = list.indices.maxByOrNull { list[it].dateTaken } ?: return@LaunchedEffect
            val justTaken = System.currentTimeMillis() - list[newest].dateTaken < 120_000
            if (r.uri == null || justTaken) {
                target = newest
            } else {
                Toast.makeText(activity, "That picture is not in the gallery library", Toast.LENGTH_SHORT).show()
                return@LaunchedEffect
            }
        }
        nav.navigate("viewer/-1/$target?q=")
    }

    NavHost(navController = nav, startDestination = "albums") {
        composable("albums") {
            AlbumsScreen(
                vm = vm,
                activity = activity,
                onOpenAlbum = { nav.navigate("album/$it") },
                onTrash = { nav.navigate("trash") },
                onSettings = { nav.navigate("settings") },
            )
        }
        composable(
            route = "album/{bucketId}",
            arguments = listOf(navArgument("bucketId") { type = NavType.LongType }),
        ) { entry ->
            val bucketId = entry.arguments?.getLong("bucketId") ?: -1L
            MediaGridScreen(
                vm = vm,
                bucketId = bucketId,
                onBack = { nav.popBackStack() },
                onOpen = { index, query ->
                    nav.navigate("viewer/$bucketId/$index?q=${Uri.encode(query)}")
                },
            )
        }
        composable(
            route = "viewer/{bucketId}/{index}?q={q}",
            arguments = listOf(
                navArgument("bucketId") { type = NavType.LongType },
                navArgument("index") { type = NavType.IntType },
                navArgument("q") {
                    type = NavType.StringType
                    defaultValue = ""
                },
            ),
        ) { entry ->
            ViewerScreen(
                vm = vm,
                bucketId = entry.arguments?.getLong("bucketId") ?: -1L,
                startIndex = entry.arguments?.getInt("index") ?: 0,
                query = entry.arguments?.getString("q").orEmpty(),
                onBack = { nav.popBackStack() },
                onEdit = { id -> nav.navigate("editor/$id") },
            )
        }
        composable(
            route = "editor/{id}",
            arguments = listOf(navArgument("id") { type = NavType.LongType }),
        ) { entry ->
            EditorScreen(
                vm = vm,
                itemId = entry.arguments?.getLong("id") ?: 0L,
                onClose = { nav.popBackStack() },
            )
        }
        composable("trash") {
            TrashScreen(vm = vm, onBack = { nav.popBackStack() })
        }
        composable("settings") {
            SettingsScreen(vm = vm, activity = activity, onBack = { nav.popBackStack() })
        }
    }
}

/** Finds the library entry for a picture another app pointed at (a MediaStore address), or -1. */
private fun indexOfRequested(list: List<MediaItem>, uri: Uri?): Int {
    if (uri == null) return -1
    val id = uri.lastPathSegment?.toLongOrNull()
    val isVideo = uri.toString().contains("/video/")
    return list.indexOfFirst {
        it.uri == uri || (id != null && uri.authority == "media" && it.id == id && it.isVideo == isVideo)
    }
}
