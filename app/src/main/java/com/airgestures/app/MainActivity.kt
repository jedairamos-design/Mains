package com.airgestures.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {

    private var canOpenApps by mutableStateOf(false)
    private var cameraDenied by mutableStateOf(false)

    private val askPermissions = registerForActivityResult(RequestMultiplePermissions()) {
        if (hasCamera()) HandWatchService.start(this) else cameraDenied = true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = SettingsStore.get(this)
        setContent {
            val watch by HandWatchService.state.collectAsStateWithLifecycle()
            val settings by store.settings.collectAsStateWithLifecycle()
            AirGesturesTheme {
                MainScreen(
                    watch = watch,
                    settings = settings,
                    canOpenApps = canOpenApps,
                    cameraDenied = cameraDenied,
                    onToggle = { if (watch.running) HandWatchService.stop(this) else start() },
                    onAllowOpenApps = { openSettings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION) },
                    onAllowCamera = { openSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS) },
                    onSetAction = store::setAction,
                    onSetRequirePalm = store::setRequirePalm,
                )
            }
        }
    }

    private fun start() {
        if (hasCamera()) return HandWatchService.start(this)
        val wanted = mutableListOf(Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT >= 33) wanted += Manifest.permission.POST_NOTIFICATIONS
        askPermissions.launch(wanted.toTypedArray())
    }

    private fun hasCamera() =
        checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun openSettings(screen: String) =
        startActivity(Intent(screen, Uri.fromParts("package", packageName, null)))

    override fun onResume() {
        super.onResume()
        // Both can change in system settings while the app is away.
        canOpenApps = Settings.canDrawOverlays(this)
        if (hasCamera()) cameraDenied = false
    }

    override fun onStart() {
        super.onStart()
        visible = true
    }

    override fun onStop() {
        visible = false
        super.onStop()
    }

    companion object {
        var visible = false
            private set
    }
}
