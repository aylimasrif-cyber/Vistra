package com.vistra.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object VColors {
    val Midnight = Color(0xFF05070C)
    val Panel = Color(0xFF0B1018)
    val Glass = Color(0xB3101824)
    val GlassStrong = Color(0xE6101824)
    val Blue = Color(0xFF2E9BFF)
    val BlueDim = Color(0x552E9BFF)
    val Line = Color(0x33FFFFFF)
    val Text = Color(0xFFEAF2FF)
    val Muted = Color(0xFF8A98AD)
    val Red = Color(0xFFFF4D5A)
    val Green = Color(0xFF3DDC84)
}

@Composable
fun VistraTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = VColors.Blue,
            onPrimary = VColors.Midnight,
            background = VColors.Midnight,
            surface = VColors.Panel,
            onSurface = VColors.Text,
            onBackground = VColors.Text,
            secondary = VColors.Blue,
        ),
        content = content,
    )
}
