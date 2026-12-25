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

    private var canOverlay by mutableStateOf(false)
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
            val navigation by NavigationService.instance.collectAsStateWithLifecycle()
            AirGesturesTheme {
                MainScreen(
                    watch = watch,
                    settings = settings,
                    hand = HandWatchService.hand.collectAsStateWithLifecycle(),
                    missing = when {
                        cameraDenied -> Missing.CAMERA
                        navigation != null -> null
                        settings.needsNavigation -> Missing.ACCESSIBILITY
                        !canOverlay -> Missing.OVERLAY
                        else -> null
                    },
                    onToggle = { if (watch.running) HandWatchService.stop(this) else start() },
                    onAllow = ::allow,
                    onSetAction = store::setAction,
                    onSetRequirePalm = store::setRequirePalm,
                    onSetPointer = store::setPointer,
                    onSetTapByHolding = store::setTapByHolding,
                    onSetPointerSpeed = store::setPointerSpeed,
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

    private fun allow(missing: Missing) {
        val app = Uri.fromParts("package", packageName, null)
        startActivity(
            when (missing) {
                Missing.CAMERA -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app)
                Missing.ACCESSIBILITY -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                Missing.OVERLAY -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, app)
            }
        )
    }

    override fun onResume() {
        super.onResume()
        // Both can change in system settings while the app is away.
        canOverlay = Settings.canDrawOverlays(this)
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
