package com.airgestures.app

import android.accessibilityservice.AccessibilityService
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
        is Action.OpenApp -> open(action.packageName)
        is Command -> if (command(action)) action.label else "Turn on Accessibility in Air Gestures"
    }

    private fun command(command: Command): Boolean = when (command) {
        Command.HOME -> press(AccessibilityService.GLOBAL_ACTION_HOME)
        Command.BACK -> press(AccessibilityService.GLOBAL_ACTION_BACK)
        Command.RECENTS -> press(AccessibilityService.GLOBAL_ACTION_RECENTS)
        Command.NOTIFICATIONS -> press(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
        Command.NEXT_PAGE -> swipe(0.8f, 0.5f, 0.2f, 0.5f)
        Command.PREVIOUS_PAGE -> swipe(0.2f, 0.5f, 0.8f, 0.5f)
        Command.SCROLL_DOWN -> swipe(0.5f, 0.7f, 0.5f, 0.3f)
        Command.SCROLL_UP -> swipe(0.5f, 0.3f, 0.5f, 0.7f)
        Command.PLAY_PAUSE -> media(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        Command.NEXT_TRACK -> media(KeyEvent.KEYCODE_MEDIA_NEXT)
        Command.PREVIOUS_TRACK -> media(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
    }

    private fun press(button: Int) = NavigationService.instance.value?.performGlobalAction(button) ?: false

    private fun swipe(fromX: Float, fromY: Float, toX: Float, toY: Float) =
        NavigationService.instance.value?.swipe(fromX, fromY, toX, toY) ?: false

    private fun media(key: Int): Boolean {
        val audio = context.getSystemService(AudioManager::class.java)
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        return true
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
}

fun PackageManager.appLabel(packageName: String): String? = try {
    getApplicationLabel(getApplicationInfo(packageName, 0)).toString()
} catch (_: PackageManager.NameNotFoundException) {
    null
}
