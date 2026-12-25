package com.livetube.player.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.livetube.player.ui.theme.LiveTubeTheme

class MainActivity : ComponentActivity() {

    private var sharedText by mutableStateOf<String?>(null)
    private var showPlayer by mutableStateOf(false)

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            handle(intent)
            askForNotifications()
        }
        setContent {
            LiveTubeTheme {
                LiveTubeApp(
                    sharedText = sharedText,
                    onSharedTextHandled = { sharedText = null },
                    showPlayer = showPlayer,
                    onShowPlayerHandled = { showPlayer = false },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        when (intent.action) {
            Intent.ACTION_SEND -> sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            ACTION_SHOW_PLAYER -> showPlayer = true
        }
    }

    /** Without it there are no playback controls in the shade and no download progress. */
    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT < 33) return
        val permission = Manifest.permission.POST_NOTIFICATIONS
        if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(permission)
        }
    }

    companion object {
        const val ACTION_SHOW_PLAYER = "com.livetube.player.SHOW_PLAYER"
    }
}
