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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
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

/** Something the user still has to allow, with the reason to show them. */
enum class Missing(val text: String, val button: String, val canBeRestricted: Boolean) {
    CAMERA(
        "The app needs the camera to see your hand. Allow it under Permissions.",
        "Open settings", canBeRestricted = false,
    ),
    ACCESSIBILITY(
        "To move a pointer, tap, scroll, and press Home and Back for you, Air Gestures has to be turned on under " +
            "Accessibility. It cannot read your screen.",
        "Open Accessibility", canBeRestricted = true,
    ),
    OVERLAY(
        "Android only lets this app open other apps in the background if you allow “Display over other apps”.",
        "Allow", canBeRestricted = true,
    ),
}

@Composable
fun MainScreen(
    watch: WatchState,
    hand: State<Hand?>,
    settings: Settings,
    missing: Missing?,
    onToggle: () -> Unit,
    onAllow: (Missing) -> Unit,
    onSetAction: (Gesture, Action) -> Unit,
    onSetRequirePalm: (Boolean) -> Unit,
    onSetPointer: (Boolean) -> Unit,
    onSetTapByHolding: (Boolean) -> Unit,
    onSetPointerSpeed: (PointerSpeed) -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf<Gesture?>(null) }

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
                Stage(watch, hand, settings, Modifier.padding(horizontal = 16.dp))
                Spacer(Modifier.height(16.dp))
                ToggleButton(watch.running, onToggle, Modifier.padding(horizontal = 16.dp))

                if (missing != null) Notice(missing) { onAllow(missing) }

                SectionTitle("Point one finger")
                SwitchRow(
                    "Pointer",
                    "Move a circle around the screen with your finger. To tap, dip your fingertip quickly " +
                        "or touch it with your thumb.",
                    settings.pointer, onSetPointer,
                )
                if (settings.pointer) {
                    SpeedRow(settings.pointerSpeed, onSetPointerSpeed)
                    SwitchRow(
                        "Hold still to tap",
                        "Keep the circle in one place for a second and it taps by itself.",
                        settings.tapByHolding, onSetTapByHolding,
                    )
                }

                // With the pointer on, a pointed finger is already taken.
                val held = if (settings.pointer) Gesture.held - Gesture.POINT else Gesture.held
                val sweepTitle = if (settings.pointer) "Sweep your open hand" else "Sweep your hand or finger"
                for ((title, gestures) in listOf(sweepTitle to Gesture.sweeps, "Hold a gesture" to held)) {
                    SectionTitle(title)
                    for (gesture in gestures) {
                        GestureRow(gesture, settings.actions.getValue(gesture)) { editing = gesture }
                    }
                }
                Spacer(Modifier.height(24.dp))
                SwitchRow(
                    "Open palm first",
                    "Show your palm before a gesture, so everyday hand movements are ignored. " +
                        "When off, holding a gesture is enough.",
                    settings.requirePalm, onSetRequirePalm,
                )
            }
        }
    }

    editing?.let { gesture ->
        ActionSheet(
            gesture = gesture,
            current = settings.actions.getValue(gesture),
            onPick = { onSetAction(gesture, it); editing = null },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun SectionTitle(text: String) = Text(
    text,
    Modifier.padding(start = 24.dp, end = 24.dp, top = 32.dp, bottom = 8.dp).semantics { heading() },
    style = MaterialTheme.typography.titleLarge,
)

/** Android greys these settings out for apps that did not come from a store: 13 and up, or 15 for overlays. */
private fun Missing.restrictedHint(): String {
    val since = if (this == Missing.OVERLAY) 35 else 33
    if (!canBeRestricted || Build.VERSION.SDK_INT < since) return ""
    return " If it is greyed out, open App info for Air Gestures, tap the ⋮ menu and choose " +
        "“Allow restricted settings”."
}

/** Shows what the app sees: your hand as a drawing, never the camera picture. */
@Composable
private fun Stage(watch: WatchState, hand: State<Hand?>, settings: Settings, modifier: Modifier) {
    val active = watch.ready || watch.triggered != null
    val lineColor by animateColorAsState(if (active) Signal else Color.White, label = "hand")
    val (title, detail) = when {
        watch.error != null -> "Stopped" to watch.error
        !watch.running -> "Camera is off" to "Start to control your phone by hand"
        watch.triggered != null -> watch.triggered.title to watch.message.orEmpty()
        watch.ready || !settings.requirePalm ->
            "Ready" to if (settings.pointer) "Point, sweep, or hold a gesture" else "Sweep or hold a gesture"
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
            val seesHand by remember { derivedStateOf { hand.value != null } }
            if (seesHand) {
                // Reading the hand only while drawing means a new frame redraws this and nothing else.
                Canvas(Modifier.fillMaxSize()) {
                    val now = hand.value ?: return@Canvas
                    // Mirrored, so it moves the way a reflection would. The frame is centred on x.
                    val centre = FRAME_ASPECT / 2
                    drawHand(now, lineColor, 5.dp.toPx()) { x, y ->
                        Offset(size.width / 2 - (x - centre) * size.height, y * size.height)
                    }
                }
            } else {
                val prompt = if (settings.requirePalm) Pose.OPEN_PALM else Pose.PINCH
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
private fun Notice(missing: Missing, onClick: () -> Unit) {
    Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp)) {
        Text(missing.text + missing.restrictedHint(), style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick, Modifier.heightIn(min = 48.dp), border = outline()) {
            Text(missing.button, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun GestureRow(gesture: Gesture, action: Action, onClick: () -> Unit) {
    val set = action != Action.Nothing
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GestureIcon(gesture, if (set) colors.onSurface else colors.outline, 44.dp)
        Spacer(Modifier.width(20.dp))
        Column {
            Text(gesture.title, style = MaterialTheme.typography.titleMedium)
            Text(actionLabel(action), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun actionLabel(action: Action): String {
    val context = LocalContext.current
    return when (action) {
        Action.Nothing -> "Not set"
        is Command -> action.label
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
private fun SwitchRow(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                detail,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Spacer(Modifier.width(16.dp))
        Switch(checked, onCheckedChange = null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpeedRow(speed: PointerSpeed, onChange: (PointerSpeed) -> Unit) {
    Column(Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) {
        Text("Pointer speed", style = MaterialTheme.typography.titleMedium)
        Text(
            "Slow is easier to aim with, but your finger has to move further.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(12.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            for (option in PointerSpeed.entries) {
                SegmentedButton(
                    selected = option == speed,
                    onClick = { onChange(option) },
                    shape = SegmentedButtonDefaults.itemShape(option.ordinal, PointerSpeed.entries.size),
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = MaterialTheme.colorScheme.primary,
                        activeContentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) { Text(option.title) }
            }
        }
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
private fun ActionSheet(gesture: Gesture, current: Action, onPick: (Action) -> Unit, onDismiss: () -> Unit) {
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
                    GestureIcon(gesture, MaterialTheme.colorScheme.onSurface, 72.dp)
                    Column {
                        Text(gesture.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                        Text(
                            gesture.howTo,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            item { Choice("Nothing", current == Action.Nothing) { onPick(Action.Nothing) } }
            for ((title, commands) in Command.entries.groupBy { if (it.isNavigation) "Move around" else "Media" }) {
                item { SheetHeading(title) }
                items(commands) { Choice(it.label, current == it) { onPick(it) } }
            }
            item { SheetHeading("Open an app") }
            items(apps, key = { it.packageName }) { app ->
                val action = Action.OpenApp(app.packageName)
                Choice(app.label, current == action, icon = app.packageName) { onPick(action) }
            }
        }
    }
}

@Composable
private fun SheetHeading(text: String) = Text(
    text,
    Modifier.padding(start = 24.dp, top = 24.dp, bottom = 8.dp).semantics { heading() },
    style = MaterialTheme.typography.titleMedium,
)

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
