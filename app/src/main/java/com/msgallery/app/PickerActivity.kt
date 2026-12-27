package com.msgallery.app

import android.content.ClipData
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.fragment.app.FragmentActivity
import com.msgallery.app.data.MediaItem
import com.msgallery.app.ui.AppRoot
import com.msgallery.app.ui.GalleryViewModel
import com.msgallery.app.ui.screens.PickRequest
import com.msgallery.app.ui.theme.MsGalleryTheme

/**
 * Ms Gallery as a picker: other apps (a browser's upload button, a chat app's attach button)
 * ask for a photo or video and this screen, with the same folder covers and search bars as the
 * main app, returns what the person taps.
 *
 * Kept apart from [MainActivity] because that one is singleTask, and a singleTask activity
 * cannot return a result to the app that asked.
 */
class PickerActivity : FragmentActivity() {

    private val vm: GalleryViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setResult(RESULT_CANCELED)

        val request = PickRequest(
            multiple = intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false),
            mimeTypes = intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)
                ?.toList()?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() }
                ?: listOfNotNull(intent.type),
        )

        setContent {
            val settings by vm.settings.collectAsState()
            MsGalleryTheme(mode = settings.theme, dynamicColor = settings.dynamicColor) {
                AppRoot(
                    vm = vm,
                    activity = this,
                    pick = request,
                    onPicked = { finishWith(it) },
                    onCancelPick = { finish() },
                )
            }
        }
    }

    private fun finishWith(items: List<MediaItem>) {
        if (items.isEmpty()) {
            finish()
            return
        }
        val result = Intent().apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            data = items.first().uri
            if (items.size > 1 || intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)) {
                val clip = ClipData.newUri(contentResolver, "media", items.first().uri)
                items.drop(1).forEach { clip.addItem(ClipData.Item(it.uri)) }
                clipData = clip
            }
        }
        setResult(RESULT_OK, result)
        finish()
    }

    override fun onStart() {
        super.onStart()
        vm.onForegrounded()
    }

    override fun onStop() {
        super.onStop()
        vm.onBackgrounded()
    }
}
