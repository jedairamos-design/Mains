package com.airgestures.app

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun MainScreen(
    watch: WatchState,
    settings: Settings,
    canOpenApps: Boolean,
    cameraDenied: Boolean,
    onToggle: () -> Unit,
    onAllowOpenApps: () -> Unit,
    onAllowCamera: () -> Unit,
    onSetAction: (Pose, Action) -> Unit,
    onSetRequirePalm: (Boolean) -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf<Pose?>(null) }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).safeDrawingPadding().padding(vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 600.dp)) {
                Text(
                    "Air Gestures",
                    Modifier.padding(horizontal = 24.dp).semantics { heading() },
                    style = MaterialTheme.typography.headlineMedium,
                )
                Spacer(Modifier.height(16.dp))
                Stage(watch, settings.requirePalm, Modifier.padding(horizontal = 16.dp))
                Spacer(Modifier.height(16.dp))
                ToggleButton(watch.running, onToggle, Modifier.padding(horizontal = 16.dp))

                if (cameraDenied) {
                    Notice(
                        "The app needs the camera to see your hand. Allow it under Permissions.",
                        "Open settings", onAllowCamera,
                    )
                } else if (!canOpenApps) {
                    Notice(
                        "Android only lets this app open other apps in the background if you allow " +
                            "“Display over other apps”." + restrictedHint(),
                        "Allow", onAllowOpenApps,
                    )
                }

                Text(
                    "Gestures",
                    Modifier.padding(start = 24.dp, top = 32.dp, bottom = 8.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                )
                for (pose in Pose.triggers) {
                    GestureRow(pose, settings.actions.getValue(pose)) { editing = pose }
                }
                Spacer(Modifier.height(24.dp))
                PalmFirstRow(settings.requirePalm, onSetRequirePalm)
            }
        }
    }

    editing?.let { pose ->
        ActionSheet(
            pose = pose,
            current = settings.actions.getValue(pose),
            onPick = { onSetAction(pose, it); editing = null },
            onDismiss = { editing = null },
        )
    }
}

/** Android 15 and up grey out the setting for apps that did not come from a store. */
private fun restrictedHint() = if (Build.VERSION.SDK_INT < 35) "" else
    " If it is greyed out, open App info for Air Gestures, tap the ⋮ menu and choose " +
        "“Allow restricted settings”."

/** Shows what the app sees: your hand as a drawing, never the camera picture. */
@Composable
private fun Stage(watch: WatchState, requirePalm: Boolean, modifier: Modifier) {
    val active = watch.ready || watch.triggered != null
    val lineColor by animateColorAsState(if (active) Signal else Color.White, label = "hand")
    val (title, detail) = when {
        watch.error != null -> "Stopped" to watch.error
        !watch.running -> "Camera is off" to "Start to control your phone by hand"
        watch.triggered != null -> watch.triggered.title to watch.message.orEmpty()
        watch.ready || !requirePalm -> "Ready" to "Make a gesture and hold it"
        else -> "Show an open palm" to "Hold it up to the front camera"
    }
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(if (isSystemInDarkTheme()) MaterialTheme.colorScheme.surfaceContainerLow else Ink)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().height(220.dp), contentAlignment = Alignment.Center) {
            val hand = watch.hand
            if (hand != null) {
                Canvas(Modifier.fillMaxSize()) {
                    // Mirrored, so it moves the way a reflection would. The frame is centred on x.
                    val centre = FRAME_ASPECT / 2
                    drawHand(hand, lineColor, 5.dp.toPx()) { x, y ->
                        Offset(size.width / 2 - (x - centre) * size.height, y * size.height)
                    }
                }
            } else {
                val prompt = if (requirePalm) Pose.OPEN_PALM else Pose.PINCH
                PoseIcon(prompt, lerp(Ink, Color.White, if (watch.running) 0.5f else 0.25f), 160.dp)
            }
        }
        Spacer(Modifier.height(16.dp))
        Column(
            Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, color = Color.White, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(detail, color = Color(0xFFB9C4D1), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        }
    }
}

/** Width over height of an upright camera frame. */
private const val FRAME_ASPECT = 0.75f

@Composable
private fun ToggleButton(running: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val size = modifier.fillMaxWidth().height(56.dp)
    if (running) {
        OutlinedButton(onClick, size, border = outline()) {
            Text("Stop watching", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
        }
    } else {
        Button(onClick, size) { Text("Start watching", style = MaterialTheme.typography.titleMedium) }
    }
}

@Composable
private fun outline() = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)

@Composable
private fun Notice(text: String, button: String, onClick: () -> Unit) {
    Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp)) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick, Modifier.heightIn(min = 48.dp), border = outline()) {
            Text(button, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun GestureRow(pose: Pose, action: Action, onClick: () -> Unit) {
    val set = action != Action.Nothing
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PoseIcon(pose, if (set) colors.onSurface else colors.outline, 44.dp)
        Spacer(Modifier.width(20.dp))
        Column {
            Text(pose.title, style = MaterialTheme.typography.titleMedium)
            Text(actionLabel(action), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun actionLabel(action: Action): String {
    val context = LocalContext.current
    return when (action) {
        Action.Nothing -> "Not set"
        Action.PlayPause -> "Play or pause"
        Action.NextTrack -> "Next track"
        is Action.OpenApp -> remember(action) {
            val name = context.packageManager.appLabel(action.packageName)
            when {
                name != null -> "Open $name"
                action.packageName == SettingsStore.YOUTUBE -> "Open YouTube in the browser"
                else -> "App is no longer installed"
            }
        }
    }
}

@Composable
private fun PalmFirstRow(checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Open palm first", style = MaterialTheme.typography.titleMedium)
            Text(
                "Show your palm before a gesture, so everyday hand movements are ignored. " +
                    "When off, holding a gesture is enough.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Spacer(Modifier.width(16.dp))
        Switch(checked, onCheckedChange = null)
    }
}

private class InstalledApp(val packageName: String, val label: String)

private fun installedApps(context: Context): List<InstalledApp> {
    val launchable = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return context.packageManager.queryIntentActivities(launchable, 0)
        .map { InstalledApp(it.activityInfo.packageName, it.loadLabel(context.packageManager).toString()) }
        .filter { it.packageName != context.packageName }
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActionSheet(pose: Pose, current: Action, onPick: (Action) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val apps by produceState(emptyList<InstalledApp>()) {
        value = withContext(Dispatchers.IO) { installedApps(context) }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(Modifier.fillMaxWidth()) {
            item {
                Row(
                    Modifier.padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    PoseIcon(pose, MaterialTheme.colorScheme.onSurface, 72.dp)
                    Column {
                        Text(pose.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                        Text(
                            pose.howTo,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            item { Choice("Nothing", current == Action.Nothing) { onPick(Action.Nothing) } }
            item { Choice("Play or pause", current == Action.PlayPause) { onPick(Action.PlayPause) } }
            item { Choice("Next track", current == Action.NextTrack) { onPick(Action.NextTrack) } }
            item {
                Text(
                    "Open an app",
                    Modifier.padding(start = 24.dp, top = 24.dp, bottom = 8.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            items(apps, key = { it.packageName }) { app ->
                val action = Action.OpenApp(app.packageName)
                Choice(app.label, current == action, icon = app.packageName) { onPick(action) }
            }
        }
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, icon: String? = null, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            AppIcon(icon)
            Spacer(Modifier.width(16.dp))
        }
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        RadioButton(
            selected, onClick = null,
            colors = RadioButtonDefaults.colors(selectedColor = MaterialTheme.colorScheme.onSurface),
        )
    }
}

@Composable
private fun AppIcon(packageName: String) {
    val packages = LocalContext.current.packageManager
    val icon by produceState<ImageBitmap?>(null, packageName) {
        value = withContext(Dispatchers.IO) {
            runCatching { packages.getApplicationIcon(packageName).toBitmap(96, 96).asImageBitmap() }.getOrNull()
        }
    }
    Box(Modifier.size(36.dp)) {
        icon?.let { Image(it, contentDescription = null, Modifier.fillMaxSize()) }
    }
}
