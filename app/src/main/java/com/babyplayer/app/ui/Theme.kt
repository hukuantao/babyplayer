package com.babyplayer.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val SunOrange = Color(0xFFFF8A3D)
val WarmBrown = Color(0xFF5D4037)
val SoftBrown = Color(0xFF8D6E63)

private val BabyColors = lightColorScheme(
    primary = SunOrange,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE0B2),
    onPrimaryContainer = Color(0xFF4E342E),
    secondary = Color(0xFF4DB6AC),
    onSecondary = Color.White,
    background = Color(0xFFFFF7EF),
    onBackground = Color(0xFF4E342E),
    surface = Color.White,
    onSurface = Color(0xFF4E342E),
)

@Composable
fun BabyPlayerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = BabyColors,
        typography = Typography(),
        content = content,
    )
}