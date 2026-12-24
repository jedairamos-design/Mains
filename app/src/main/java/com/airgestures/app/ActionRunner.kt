package com.airgestures.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.view.KeyEvent
import androidx.core.net.toUri

class ActionRunner(private val context: Context) {

    /** Runs the action and returns a short line saying what happened. */
    fun run(action: Action): String = when (action) {
        Action.Nothing -> ""
        Action.PlayPause -> press(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "Play or pause")
        Action.NextTrack -> press(KeyEvent.KEYCODE_MEDIA_NEXT, "Next track")
        is Action.OpenApp -> open(action.packageName)
    }

    private fun open(packageName: String): String {
        val launch = context.packageManager.getLaunchIntentForPackage(packageName)
        val intent = launch
            ?: if (packageName == SettingsStore.YOUTUBE) {
                Intent(Intent.ACTION_VIEW, "https://www.youtube.com".toUri())
            } else {
                return "App is no longer installed"
            }
        return try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "Opening ${context.packageManager.appLabel(packageName) ?: "YouTube"}"
        } catch (_: ActivityNotFoundException) {
            "Nothing on this phone can open that"
        }
    }

    private fun press(key: Int, label: String): String {
        val audio = context.getSystemService(AudioManager::class.java)
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        return label
    }
}

fun PackageManager.appLabel(packageName: String): String? = try {
    getApplicationLabel(getApplicationInfo(packageName, 0)).toString()
} catch (_: PackageManager.NameNotFoundException) {
    null
}
