package com.airgestures.app

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What a gesture does. [id] is what gets stored. */
sealed class Action(val id: String) {
    data object Nothing : Action("none")
    data object PlayPause : Action("media:play_pause")
    data object NextTrack : Action("media:next")
    data class OpenApp(val packageName: String) : Action("app:$packageName")

    companion object {
        fun parse(id: String): Action = when {
            id == PlayPause.id -> PlayPause
            id == NextTrack.id -> NextTrack
            id.startsWith("app:") -> OpenApp(id.removePrefix("app:"))
            else -> Nothing
        }
    }
}

data class Settings(
    val actions: Map<Pose, Action>,
    val requirePalm: Boolean,
)

/** One instance for the whole process, so the screen and the service always agree. */
class SettingsStore private constructor(private val prefs: SharedPreferences) {
    private val state = MutableStateFlow(read())
    val settings: StateFlow<Settings> = state.asStateFlow()

    fun setAction(pose: Pose, action: Action) = save { putString(pose.name, action.id) }
    fun setRequirePalm(value: Boolean) = save { putBoolean(REQUIRE_PALM, value) }

    private fun save(change: SharedPreferences.Editor.() -> Unit) {
        prefs.edit(action = change)
        state.value = read()
    }

    private fun read() = Settings(
        actions = Pose.triggers.associateWith { pose ->
            val default = if (pose == Pose.PINCH) Action.OpenApp(YOUTUBE) else Action.Nothing
            Action.parse(prefs.getString(pose.name, null) ?: default.id)
        },
        requirePalm = prefs.getBoolean(REQUIRE_PALM, true),
    )

    companion object {
        const val YOUTUBE = "com.google.android.youtube"
        private const val REQUIRE_PALM = "require_palm"

        @Volatile private var instance: SettingsStore? = null

        fun get(context: Context): SettingsStore = instance ?: synchronized(this) {
            instance ?: SettingsStore(
                context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
            ).also { instance = it }
        }
    }
}
