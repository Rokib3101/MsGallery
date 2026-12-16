package com.msgallery.app

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.msgallery.app.ui.AppRoot
import com.msgallery.app.ui.GalleryViewModel
import com.msgallery.app.ui.theme.MsGalleryTheme
import kotlinx.coroutines.launch

// FragmentActivity (not just ComponentActivity) because BiometricPrompt needs it.
class MainActivity : FragmentActivity() {

    private val vm: GalleryViewModel by viewModels()

    private val systemDialog =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            vm.onSystemDialogResult(result.resultCode == RESULT_OK)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    vm.intents.collect { systemDialog.launch(IntentSenderRequest.Builder(it).build()) }
                }
                launch {
                    vm.messages.collect {
                        Toast.makeText(this@MainActivity, it, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        if (savedInstanceState == null) handleIncoming(intent)

        setContent {
            val settings by vm.settings.collectAsState()
            MsGalleryTheme(mode = settings.theme, dynamicColor = settings.dynamicColor) {
                AppRoot(vm = vm, activity = this)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncoming(intent)
    }

    /** Camera apps open the gallery by asking to view a picture, or to open "the gallery" with no picture. */
    private fun handleIncoming(intent: Intent?) {
        intent ?: return
        val action = intent.action
        val wantsGallery = action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_APP_GALLERY)
        val wantsPicture = action == Intent.ACTION_VIEW || action == "com.android.camera.action.REVIEW"
        if (!wantsGallery && !wantsPicture) return
        vm.requestView(if (wantsPicture) intent.data else null)
        vm.refresh() // a photo that was only just taken may not be in our list yet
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
