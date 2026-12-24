package com.airgestures.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** The one accent. It means "on" or "the phone is ready for your hand". */
val Signal = Color(0xFFFFC72E)
val Ink = Color(0xFF12161C)

private val Light = lightColorScheme(
    primary = Signal,
    onPrimary = Ink,
    background = Color(0xFFF4F6F8),
    onBackground = Ink,
    surface = Color(0xFFF4F6F8),
    onSurface = Ink,
    onSurfaceVariant = Color(0xFF4A5563),
    surfaceContainerLow = Color.White,
    surfaceContainerHighest = Color(0xFFDDE3EA),
    outline = Color(0xFF697586),
    outlineVariant = Color(0xFFD3DAE2),
)

private val Dark = darkColorScheme(
    primary = Signal,
    onPrimary = Ink,
    background = Color(0xFF0C0F13),
    onBackground = Color(0xFFEDF1F5),
    surface = Color(0xFF0C0F13),
    onSurface = Color(0xFFEDF1F5),
    onSurfaceVariant = Color(0xFFA9B4C2),
    surfaceContainerLow = Color(0xFF171C23),
    surfaceContainerHighest = Color(0xFF2B333D),
    outline = Color(0xFF8491A1),
    outlineVariant = Color(0xFF2B333D),
)

@Composable
fun AirGesturesTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = if (isSystemInDarkTheme()) Dark else Light,
    content = content,
)
