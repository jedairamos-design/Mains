package com.airgestures.app

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What a gesture does. [id] is what gets stored. */
sealed interface Action {
    val id: String

    data object Nothing : Action { override val id = "none" }
    data class OpenApp(val packageName: String) : Action { override val id = "app:$packageName" }

    companion object {
        fun parse(id: String): Action =
            if (id.startsWith("app:")) OpenApp(id.removePrefix("app:"))
            else Command.entries.find { it.id == id } ?: Nothing
    }
}

enum class Command(override val id: String, val label: String) : Action {
    HOME("nav:home", "Home"),
    BACK("nav:back", "Back"),
    RECENTS("nav:recents", "Recent apps"),
    NOTIFICATIONS("nav:notifications", "Notifications"),
    NEXT_PAGE("nav:next_page", "Next page"),
    PREVIOUS_PAGE("nav:previous_page", "Previous page"),
    SCROLL_DOWN("nav:scroll_down", "Scroll down"),
    SCROLL_UP("nav:scroll_up", "Scroll up"),
    PLAY_PAUSE("media:play_pause", "Play or pause"),
    NEXT_TRACK("media:next", "Next track"),
    PREVIOUS_TRACK("media:previous", "Previous track");

    /** Whether it goes through [NavigationService]. */
    val isNavigation get() = id.startsWith("nav:")
}

data class Settings(
    val actions: Map<Gesture, Action>,
    val requirePalm: Boolean,
    val pointer: Boolean = true,
    /** Whether holding the pointer still taps. */
    val tapByHolding: Boolean = false,
    val pointerSpeed: PointerSpeed = PointerSpeed.NORMAL,
) {
    val enabled = actions.filterValues { it != Action.Nothing }.keys

    /** Opening an app is a destination. After anything else you probably have more to do. */
    val keepsReady = actions.filterValues { it is Command }.keys
    val needsNavigation = pointer || actions.values.any { it is Command && it.isNavigation }
}

/** One instance for the whole process, so the screen and the service always agree. */
class SettingsStore private constructor(private val prefs: SharedPreferences) {
    private val state = MutableStateFlow(read())
    val settings: StateFlow<Settings> = state.asStateFlow()

    fun setAction(gesture: Gesture, action: Action) = save { putString(gesture.name, action.id) }
    fun setRequirePalm(value: Boolean) = save { putBoolean(REQUIRE_PALM, value) }

    fun setPointer(value: Boolean) = save { putBoolean(POINTER, value) }
    fun setPointerSpeed(value: PointerSpeed) = save { putString(POINTER_SPEED, value.name) }
    fun setTapByHolding(value: Boolean) = save { putBoolean(TAP_BY_HOLDING, value) }

    private fun save(change: SharedPreferences.Editor.() -> Unit) {
        prefs.edit(action = change)
        state.value = read()
    }

    private fun read() = Settings(
        actions = Gesture.entries.associateWith { gesture ->
            prefs.getString(gesture.name, null)?.let(Action::parse) ?: DEFAULTS[gesture] ?: Action.Nothing
        },
        requirePalm = prefs.getBoolean(REQUIRE_PALM, true),
        pointer = prefs.getBoolean(POINTER, true),
        tapByHolding = prefs.getBoolean(TAP_BY_HOLDING, false),
        pointerSpeed = prefs.getString(POINTER_SPEED, null).let { name -> PointerSpeed.entries.find { it.name == name } }
            ?: PointerSpeed.NORMAL,
    )

    companion object {
        const val YOUTUBE = "com.google.android.youtube"
        private const val REQUIRE_PALM = "require_palm"
        private const val POINTER = "pointer"
        private const val TAP_BY_HOLDING = "tap_by_holding"
        private const val POINTER_SPEED = "pointer_speed"

        private val DEFAULTS = mapOf(
            Gesture.SWEEP_RIGHT to Command.NEXT_PAGE,
            Gesture.SWEEP_LEFT to Command.PREVIOUS_PAGE,
            Gesture.SWEEP_UP to Command.SCROLL_DOWN,
            Gesture.SWEEP_DOWN to Command.SCROLL_UP,
            Gesture.FIST to Command.HOME,
            Gesture.THUMBS_UP to Command.BACK,
            Gesture.PEACE to Command.RECENTS,
            Gesture.PINCH to Action.OpenApp(YOUTUBE),
        )

        @Volatile private var instance: SettingsStore? = null

        fun get(context: Context): SettingsStore = instance ?: synchronized(this) {
            instance ?: SettingsStore(
                context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
            ).also { instance = it }
        }
    }
}
